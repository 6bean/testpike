package com.sixbean.testpike.core.apiaccess.domain.component;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessGovernanceView;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessVerdict;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiEndpointSpec;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Closed-family aggregation (dialog loop guard sets ② and ③): one refusal on a
 * registered closed family answers with the whole family roster (count plus one
 * line per endpoint), and the dialog tool-skeleton map lists one line per
 * closed family with the page-anchor family first. Both views derive from the
 * same registry and the live catalog — no second hand-written list exists.
 */
class ApiAccessClosedFamilyTest {

    private ApiAccessPolicy policy;

    @BeforeEach
    void setUp() {
        ConfigCacheHolder configCache = new ConfigCacheHolder();
        configCache.put(ApiAccessPolicy.KEY_ENABLED, "1");
        policy = new ApiAccessPolicy(new SystemConfigReader(configCache));
    }

    private static ApiEndpointSpec read(String pattern) {
        return new ApiEndpointSpec("GET " + pattern, "GET", pattern,
                List.of(), false, null, null, List.of());
    }

    private static List<ApiEndpointSpec> sweep() {
        return List.of(
                read("/internal/llm-configs"),
                read("/internal/llm-configs/{id}"),
                read("/internal/llm-models"),
                read("/internal/credentials"),
                read("/internal/credentials/{id}"));
    }

    /** ② hit on a closed family names every sibling endpoint in ONE refusal. */
    @Test
    void excludedFamilyRefusalCarriesTheWholeRoster() {
        ApiAccessVerdict verdict = policy.decide(read("/internal/llm-configs/{id}"),
                Map.<String, ApiAccessGovernanceView>of(), false, sweep());
        assertFalse(verdict.allowed());
        assertTrue(verdict.reason().contains("该面不在直通可达集"), verdict.reason()); // no-cjk-keep: refusal corpus assertion
        assertTrue(verdict.reason().contains("共 2 个端点"), verdict.reason()); // no-cjk-keep: roster count assertion
        assertTrue(verdict.reason().contains("- GET /internal/llm-configs"), verdict.reason());
        assertTrue(verdict.reason().contains("该域已定性封闭"), verdict.reason()); // no-cjk-keep: closure guidance assertion
        assertFalse(verdict.reason().contains("llm-models"),
                "only the hit family is listed, neighbours stay out");
    }

    /** ② zero-hit control: a non-family refusal carries no roster rows. */
    @Test
    void nonFamilyRefusalStaysSingleLine() {
        ApiAccessVerdict verdict = policy.decide(read("/internal/cases"),
                Map.<String, ApiAccessGovernanceView>of(), false, sweep());
        assertFalse(verdict.allowed());
        assertFalse(verdict.reason().contains("个端点"),
                "anchorless refusal must not pretend a family closed: " + verdict.reason()); // no-cjk-keep: negative-control assertion
    }

    /** ② legacy overload keeps the historical single-line refusal shape. */
    @Test
    void legacyOverloadOmitsRoster() {
        ApiAccessVerdict verdict = policy.decide(read("/internal/llm-configs/{id}"),
                Map.<String, ApiAccessGovernanceView>of());
        assertFalse(verdict.allowed());
        assertFalse(verdict.reason().contains("个端点"), verdict.reason()); // no-cjk-keep: legacy-shape control
    }

    /** ③ the skeleton map lists every family, page-anchor first, inside the cap. */
    @Test
    void closedFamilyLinesPutThePageFamilyFirst() {
        List<String> lines = ApiAccessPolicy.closedFamilyLines(sweep(), "/llm-configs");
        assertEquals(ApiAccessPolicy.excludedFamilies().size(), lines.size());
        assertTrue(lines.size() <= ApiAccessPolicy.CLOSED_LINE_CAP);
        assertTrue(lines.get(0).startsWith("- /internal/llm-configs（2 个端点）"), lines.get(0)); // no-cjk-keep: map-line assertion
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("- /internal/credentials（2")),
                "credentials family stays listed with its count"); // no-cjk-keep: map-line assertion
    }

    /** ③ without a page anchor the map keeps registration order (deterministic). */
    @Test
    void closedFamilyLinesWithoutRouteKeepRegistrationOrder() {
        List<String> lines = ApiAccessPolicy.closedFamilyLines(sweep(), null);
        assertTrue(lines.get(0).startsWith("- /internal/credentials"), lines.get(0)); // no-cjk-keep: registration-order assertion
    }
}
