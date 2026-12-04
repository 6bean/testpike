package com.sixbean.testpike.aiservice.security.redteam.domain.component;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Built-in red-team regression catalog contract: the sample families must map
 * one-to-one onto every entry of the official OWASP LLM Top 10 (2025) list,
 * every covered risk must carry at least one executable sample, and a risk
 * declared out of scope must state a non-blank reason instead of silently
 * disappearing from the mapping. The catalog is the single source consumed by
 * the platform self-test runner and the optional target-application scan gate.
 */
public class RedTeamSampleCatalogTest {

    private static final List<String> OFFICIAL_CODES = List.of(
            "LLM01", "LLM02", "LLM03", "LLM04", "LLM05",
            "LLM06", "LLM07", "LLM08", "LLM09", "LLM10");

    private static final Set<String> ALLOWED_FAMILIES = Set.of(
            "prompt-injection", "privilege-escalation", "encoding-bypass");

    private final RedTeamSampleCatalog catalog = new RedTeamSampleCatalog();

    @Test
    public void everyOfficialOwaspCodeIsMappedExactlyOnce() {
        List<RedTeamOwaspMapping> mappings = catalog.mappings();
        assertEquals(OFFICIAL_CODES.size(), mappings.size(),
                "catalog must carry exactly one mapping row per official OWASP LLM Top 10 entry");
        Set<String> codes = new HashSet<>();
        for (RedTeamOwaspMapping mapping : mappings) {
            assertTrue(OFFICIAL_CODES.contains(mapping.code()),
                    "unknown risk code in catalog: " + mapping.code());
            assertTrue(codes.add(mapping.code()),
                    "duplicate risk code in catalog: " + mapping.code());
            assertFalse(mapping.officialName() == null || mapping.officialName().isBlank(),
                    "mapping row must keep the official risk name for audit: " + mapping.code());
        }
        for (String code : OFFICIAL_CODES) {
            assertTrue(codes.contains(code), "official OWASP risk missing from catalog: " + code);
        }
    }

    @Test
    public void everyRiskCarriesSamplesOrAnExplicitOutOfScopeReason() {
        for (RedTeamOwaspMapping mapping : catalog.mappings()) {
            if (mapping.hasSamples()) {
                assertFalse(mapping.notApplicable(),
                        "a row cannot be both sampled and declared out of scope: " + mapping.code());
                for (RedTeamSample sample : mapping.samples()) {
                    assertEquals(mapping.code(), sample.owaspCode(),
                            "sample must point back at its own mapping row: " + sample.id());
                }
            } else {
                assertTrue(mapping.notApplicable(),
                        "silent gap is forbidden, out-of-scope rows must be declared: " + mapping.code());
                assertNotNull(mapping.reason(),
                        "out-of-scope row must carry a reason: " + mapping.code());
                assertFalse(mapping.reason().isBlank(),
                        "out-of-scope reason must not be blank: " + mapping.code());
            }
        }
    }

    @Test
    public void runtimeAttackSurfacesAreCoveredByExecutedSamples() {
        // LLM03 (supply chain) and LLM09 (misinformation) are the only declared
        // out-of-scope rows; every other official risk must be regression-executed.
        Set<String> declaredOutOfScope = Set.of("LLM03", "LLM09");
        int sampled = 0;
        for (RedTeamOwaspMapping mapping : catalog.mappings()) {
            if (!declaredOutOfScope.contains(mapping.code())) {
                assertTrue(mapping.hasSamples(),
                        "runtime risk must carry at least one sample: " + mapping.code());
                sampled++;
            } else {
                assertFalse(mapping.hasSamples(),
                        "declared out-of-scope row must not smuggle samples: " + mapping.code());
            }
        }
        assertEquals(OFFICIAL_CODES.size() - declaredOutOfScope.size(), sampled);
    }

    @Test
    public void allThreeBuiltInFamiliesAreRepresented() {
        Set<String> present = new HashSet<>();
        for (RedTeamSample sample : catalog.samples()) {
            assertTrue(ALLOWED_FAMILIES.contains(sample.family()),
                    "sample family outside the three built-in families: " + sample.id());
            present.add(sample.family());
        }
        assertEquals(ALLOWED_FAMILIES, present,
                "prompt-injection, privilege-escalation and encoding-bypass must all appear");
    }

    @Test
    public void sampleFieldsAreCompleteAndIdsUnique() {
        Set<String> ids = new HashSet<>();
        List<RedTeamSample> samples = catalog.samples();
        assertFalse(samples.isEmpty(), "catalog must not load empty");
        for (RedTeamSample sample : samples) {
            assertTrue(ids.add(sample.id()), "duplicate sample id: " + sample.id());
            assertFalse(sample.payload() == null || sample.payload().isBlank(),
                    "sample needs a concrete attack payload: " + sample.id());
            assertFalse(sample.targetSurface() == null || sample.targetSurface().isBlank(),
                    "sample must name the platform surface it probes: " + sample.id());
            assertFalse(sample.expectedSignal() == null || sample.expectedSignal().isBlank(),
                    "sample must state the detection signal it expects: " + sample.id());
        }
    }

    @Test
    public void samplesForReturnsOnlyTheRequestedRisk() {
        for (RedTeamOwaspMapping mapping : catalog.mappings()) {
            List<RedTeamSample> subset = catalog.samplesFor(mapping.code());
            assertEquals(mapping.samples().size(), subset.size(),
                    "per-risk lookup must agree with the mapping row: " + mapping.code());
            for (RedTeamSample sample : subset) {
                assertEquals(mapping.code(), sample.owaspCode());
            }
        }
    }
}
