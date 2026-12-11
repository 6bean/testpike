package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityDetailView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityPageView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the capability discovery face: paging, filtering, scope intersection
 * and the describe shape.
 *
 * <p>Assertions are derived from the rows the registry really holds instead of
 * hard-coded counts, so the seed may grow without turning this contract red while
 * a paging gap, a filter that ignores its input, or a scope leak still does.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpCapabilityDiscoveryContractTest {

    private static final int PAGE_SIZE = 5;

    @Autowired
    private McpCapabilityService service;

    private List<String> allScopes() {
        return service.listActive().stream().map(McpCapabilityView::scope).distinct().toList();
    }

    @Test
    void pagingCoversTheWholeRegistryWithoutGapsOrRepeats() {
        List<McpCapabilityView> full = service.listActive();
        assertFalse(full.isEmpty(), "the registry must hold at least one active row");

        List<String> collected = new ArrayList<>();
        int page = 1;
        while (true) {
            McpCapabilityPageView view = service.pageActive(null, null, page, PAGE_SIZE, allScopes());
            assertEquals(full.size(), view.total(),
                    "total must report the full filtered count on every page");
            assertEquals(page, view.page());
            assertEquals(PAGE_SIZE, view.pageSize());
            assertTrue(view.list().size() <= PAGE_SIZE, "a page must never exceed the page size");
            view.list().forEach(row -> collected.add(row.capabilityKey()));
            if (view.list().size() < PAGE_SIZE) {
                break;
            }
            page++;
        }

        assertEquals(full.stream().map(McpCapabilityView::capabilityKey).toList(), collected,
                "pages must concatenate to the full registry in registry order");
        assertEquals(collected.size(), new LinkedHashSet<>(collected).size(),
                "paging must not repeat rows across pages");
    }

    @Test
    void domainAndKeywordNarrowThePage() {
        List<McpCapabilityView> full = service.listActive();
        String domain = full.stream().map(McpCapabilityView::rbacDomain)
                .filter(value -> value != null && !value.isBlank()).findFirst().orElseThrow();

        McpCapabilityPageView byDomain = service.pageActive(domain, null, 1, PAGE_SIZE, allScopes());
        long expectedInDomain = full.stream().filter(row -> domain.equals(row.rbacDomain())).count();
        assertEquals(expectedInDomain, byDomain.total());
        assertTrue(byDomain.list().stream().allMatch(row -> domain.equals(row.rbacDomain())),
                "a domain filter must not return rows of another domain");

        McpCapabilityView sample = full.get(0);
        String keyword = sample.capabilityKey().substring(0, Math.min(6, sample.capabilityKey().length()));
        List<McpCapabilityView> hits = service.search(keyword, allScopes());
        assertTrue(hits.stream().anyMatch(row -> row.capabilityKey().equals(sample.capabilityKey())),
                "searching a capability key must find that capability");
        assertTrue(hits.stream().allMatch(row -> containsKeyword(row, keyword)),
                "every search hit must match the keyword on key, title or path");
        long expectedHits = full.stream().filter(row -> containsKeyword(row, keyword)).count();
        assertEquals(expectedHits, hits.size(), "search must return every matching row and nothing else");
    }

    @Test
    void scopeIntersectionNeverLeaksAnUngrantedCapability() {
        List<McpCapabilityView> full = service.listActive();
        String scope = full.get(0).scope();

        McpCapabilityPageView granted = service.pageActive(null, null, 1, PAGE_SIZE, List.of(scope));
        long inScope = full.stream().filter(row -> scope.equals(row.scope())).count();
        assertEquals(inScope, granted.total());
        assertTrue(granted.list().stream().allMatch(row -> scope.equals(row.scope())),
                "a token granted one scope must see only that scope");

        assertEquals(0, service.pageActive(null, null, 1, PAGE_SIZE, List.of()).total(),
                "a token without any mcp scope addresses nothing");
        assertEquals(0, service.pageActive(null, null, 1, PAGE_SIZE, null).total(),
                "a null scope set must behave like an empty one, never like an unrestricted one");

        Set<String> everyScope = new LinkedHashSet<>(allScopes());
        assertEquals(full.size(), service.pageActive(null, null, 1, PAGE_SIZE, everyScope).total(),
                "granting every scope must expose the whole registry");
    }

    @Test
    void describeCarriesRequestShapeWriteFlagScopeAndPageAnchor() {
        List<McpCapabilityView> full = service.listActive();
        McpCapabilityView sample = full.get(0);

        Optional<McpCapabilityDetailView> described = service.describe(sample.capabilityKey(), allScopes());
        assertTrue(described.isPresent(), "an active capability must be describable");
        McpCapabilityDetailView detail = described.orElseThrow();

        assertEquals(sample.capabilityKey(), detail.capabilityKey());
        assertEquals(sample.method(), detail.method());
        assertEquals(sample.path(), detail.path());
        assertEquals(sample.scope(), detail.scope());
        assertEquals(sample.writeFlag(), detail.writeFlag());
        assertEquals(sample.confirmMode(), detail.confirmMode());
        assertNotNull(detail.requestSchema(), "describe must carry the request shape");
        assertTrue(detail.requestSchema().trim().startsWith("{"),
                "the request shape is a JSON schema with an object root");
        assertFalse(detail.titleZh().isBlank(), "describe must carry the operator-facing titles");

        full.stream().filter(McpCapabilityView::writeFlag).findFirst().ifPresent(write -> {
            McpCapabilityDetailView writeDetail =
                    service.describe(write.capabilityKey(), allScopes()).orElseThrow();
            assertTrue(writeDetail.idempotentRequired(),
                    "a write capability must be described as requiring an idempotency key");
            assertTrue(writeDetail.writeFlag(), "a write capability must be described as writing");
        });

        Optional<McpCapabilityDetailView> unknown = service.describe("no_such_capability", allScopes());
        assertTrue(unknown.isEmpty(), "an unregistered key must describe as absent");
        Optional<McpCapabilityDetailView> outOfScope =
                service.describe(sample.capabilityKey(), List.of("mcp.unrelated"));
        assertTrue(outOfScope.isEmpty(), "describe must not hand out a capability the token cannot address");
    }

    @Test
    void pagingRefusesNonPositiveBoundsWithGuidance() {
        ServiceException badPage = assertThrows(ServiceException.class,
                () -> service.pageActive(null, null, 0, PAGE_SIZE, allScopes()));
        assertTrue(badPage.getMessage().contains("page"),
                "the refusal must name the offending parameter: " + badPage.getMessage());
        assertThrows(ServiceException.class,
                () -> service.pageActive(null, null, 1, 0, allScopes()));
    }

    private boolean containsKeyword(McpCapabilityView row, String keyword) {
        String lower = keyword.toLowerCase();
        return row.capabilityKey().toLowerCase().contains(lower)
                || row.titleZh().toLowerCase().contains(lower)
                || row.titleEn().toLowerCase().contains(lower)
                || row.path().toLowerCase().contains(lower);
    }
}
