package com.sixbean.testpike.core.aichat.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.cases.domain.component.PlainReferenceAutoAssembler;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Consumer contract over the case-write draft payload: the three
 * fixture shapes fixed by the ruling — unique hit decorates with a revocable
 * entry, ambiguity becomes a card candidate without touching the text, a
 * revoked entry is undone at landing — plus the noise-floor hot key and the
 * conservative guards around author-typed text.
 */
class DraftReferenceAssemblyTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ConfigCacheHolder configCacheHolder = new ConfigCacheHolder();
    private DraftReferenceAssembly assembly;

    @BeforeEach
    void wireComponent() {
        assembly = new DraftReferenceAssembly(null, new PlainReferenceAutoAssembler(),
                configCacheHolder, mapper);
    }

    @Test
    void uniqueHitDecoratesStepAndRecordsRevocableEntry() throws Exception {
        String payload = """
                {"title":"login case","steps":[{"stepNo":1,
                "description":"open base_url then submit","isAssert":0}]}""";
        String woven = assembly.decorateStepsText(payload,
                Map.of("ENV", List.of("base_url")), 3);
        JsonNode root = mapper.readTree(woven);
        JsonNode step = root.path("steps").get(0);
        assertEquals("open {{ENV:base_url}} then submit", step.path("description").asText());
        JsonNode autoRef = step.path("autoRefs").get(0);
        assertEquals("ENV", autoRef.path("family").asText());
        assertEquals("base_url", autoRef.path("key").asText());
        assertEquals("base_url", autoRef.path("token").asText());
        assertFalse(autoRef.path("revoked").asBoolean(true));
        assertTrue(autoRef.path("id").asText().startsWith("ENV:base_url@"));
    }

    @Test
    void ambiguousTokenStaysUndecoratedAndBecomesCardCandidate() throws Exception {
        String payload = """
                {"steps":[{"stepNo":1,"description":"load api_token from vault"}]}""";
        String woven = assembly.decorateStepsText(payload,
                Map.of("ENV", List.of("api_token"), "CRED", List.of("api_token")), 3);
        JsonNode root = mapper.readTree(woven);
        assertEquals("load api_token from vault",
                root.path("steps").get(0).path("description").asText());
        assertFalse(root.path("steps").get(0).has("autoRefs"));
        JsonNode candidate = root.path("refCandidates").get(0);
        assertEquals("api_token", candidate.path("token").asText());
        assertEquals(List.of("{{CRED:api_token}}", "{{ENV:api_token}}"),
                mapper.convertValue(candidate.path("proposals"),
                        mapper.getTypeFactory().constructCollectionType(List.class, String.class)));
    }

    @Test
    void revokedEntryIsUndoneAtLandingKeepingOtherDecorations() throws Exception {
        String payload = """
                {"steps":[{"stepNo":1,"description":"open base_url with api_secret"}]}""";
        String woven = assembly.decorateStepsText(payload,
                Map.of("ENV", List.of("base_url"), "CRED", List.of("api_secret")), 3);
        JsonNode step = mapper.readTree(woven).path("steps").get(0);
        String decorated = step.path("description").asText();
        assertEquals("open {{ENV:base_url}} with {{CRED:api_secret}}", decorated);
        ((com.fasterxml.jackson.databind.node.ObjectNode) step.path("autoRefs").get(0))
                .put("revoked", true);
        assertEquals("open base_url with {{CRED:api_secret}}",
                assembly.applyRevocations(decorated, step.path("autoRefs")));
    }

    @Test
    void revokeSkipsCanonicalThatNoLongerOccursExactlyOnce() {
        String edited = "check {{ENV:token_x}} and {{ENV:token_x}} again";
        JsonNode autoRefs = mapper.createObjectNode()
                .put("revoked", true).put("canonical", "{{ENV:token_x}}").put("token", "token_x");
        assertEquals(edited, assembly.applyRevocations(edited, autoRefs));
    }

    @Test
    void shortTokensIgnoredUntilHotKeyLowersTheFloor() {
        Map<String, List<String>> catalog = Map.of("ENV", List.of("port"));
        String payload = "{\"steps\":[{\"description\":\"set port value\"}]}";
        assertEquals(payload, assembly.decorateStepsText(payload, catalog, 5));
        String woven = assembly.decorateStepsText(payload, catalog, 3);
        assertTrue(woven.contains("{{ENV:port}}"));
    }

    @Test
    void noiseFloorReadsHotKeyAndFallsBackConservatively() {
        assertEquals(3, assembly.currentMinTokenLength());
        configCacheHolder.put(DraftReferenceAssembly.MIN_TOKEN_LENGTH_KEY, "7");
        assertEquals(7, assembly.currentMinTokenLength());
        configCacheHolder.put(DraftReferenceAssembly.MIN_TOKEN_LENGTH_KEY, "not-a-number");
        assertEquals(3, assembly.currentMinTokenLength());
    }

    @Test
    void authorWrittenCanonicalSpanIsNeverReCut() {
        String payload = "{\"steps\":[{\"description\":\"use {{ENV:base_url}} now\"}]}";
        assertEquals(payload, assembly.decorateStepsText(payload,
                Map.of("ENV", List.of("base_url")), 3));
    }

    @Test
    void payloadsWithoutStepsPassThroughUntouched() {
        String array = "[1,2,3]";
        assertEquals(array, assembly.decorateStepsText(array, Map.of("ENV", List.of("x_y")), 3));
        String noSteps = "{\"title\":\"only a title\"}";
        assertEquals(noSteps, assembly.decorateStepsText(noSteps, Map.of("ENV", List.of("x_y")), 3));
    }

    @Test
    void identicalAmbiguousTokenAcrossStepsListsOneCandidate() throws Exception {
        String payload = """
                {"steps":[{"description":"load api_token first"},
                {"description":"reuse api_token later"}]}""";
        String woven = assembly.decorateStepsText(payload,
                Map.of("ENV", List.of("api_token"), "CRED", List.of("api_token")), 3);
        assertEquals(1, mapper.readTree(woven).path("refCandidates").size());
    }
}
