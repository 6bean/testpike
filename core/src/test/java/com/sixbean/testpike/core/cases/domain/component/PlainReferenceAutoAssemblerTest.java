package com.sixbean.testpike.core.cases.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plain-language auto-assembly contract (three fixed shapes required by the
 * batch: unique-hit decoration, ambiguous draft candidate, false-hit revert)
 * plus the fail-closed boundaries: canonical spans, dotted paths, bare
 * colon forms, noise floor, retired family refusal, catalog-spelling win.
 */
class PlainReferenceAutoAssemblerTest {

    private final PlainReferenceAutoAssembler assembler = new PlainReferenceAutoAssembler();

    @Test
    void uniqueHitsAcrossThreeFamiliesGetCanonicalSpans() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("timeout"), List.of("login"), List.of("password"));
        // "login" is adjacent to CJK on both sides — the real shape of Chinese
        // step descriptions; identifier runs must still be found and decorated.
        PlainReferenceAssemblyResult result =
                assembler.assemble("点击 login 后等待 timeout 再校验 password", catalog); // no-cjk-keep: CJK-adjacency fixture is the subject under test
        assertEquals(3, result.hits().size());
        assertTrue(result.assembledText().contains("{{DATA:login}}"));
        assertTrue(result.assembledText().contains("{{ENV:timeout}}"));
        assertTrue(result.assembledText().contains("{{CRED:password}}"));
        assertEquals("点击 login 后等待 timeout 再校验 password", result.originalText()); // no-cjk-keep: same fixture assertion
        assertTrue(result.changed());
    }

    @Test
    void crossFamilyAmbiguityYieldsDraftCandidateNotAutoHit() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of(), List.of("password"), List.of("password"));
        PlainReferenceAssemblyResult result =
                assembler.assemble("用 password 登录", catalog); // no-cjk-keep: ambiguous-token fixture with CJK prose
        assertEquals(0, result.hits().size());
        assertEquals(result.assembledText(), result.originalText());
        assertEquals(1, result.candidates().size());
        ReferenceAssemblyCandidate candidate = result.candidates().get(0);
        assertEquals("password", candidate.rawToken());
        assertEquals(List.of("{{CRED:password}}", "{{DATA:password}}"), candidate.proposalForms());
    }

    @Test
    void sameFamilySpellingClashStaysCandidate() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of(), List.of("Timeout", "timeout"), List.of());
        PlainReferenceAssemblyResult result = assembler.assemble("读取 timeout", catalog); // no-cjk-keep: spelling-clash fixture with CJK prose
        assertEquals(0, result.hits().size());
        assertEquals(1, result.candidates().size());
        assertEquals(List.of("{{DATA:Timeout}}", "{{DATA:timeout}}"),
                result.candidates().get(0).proposalForms());
    }

    @Test
    void authorPartialFormsAreNeverReCut() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("timeout"), List.of(), List.of());
        String text = "Use {{ENV:timeout}} and api.timeout and ENV:timeout forms.";
        PlainReferenceAssemblyResult result = assembler.assemble(text, catalog);
        assertEquals(0, result.hits().size());
        assertEquals(0, result.candidates().size());
        assertEquals(text, result.assembledText());
    }

    @Test
    void shortTokenFloorSuppressesNoiseOnBothSides() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("id"), List.of(), List.of());
        PlainReferenceAssemblyResult fallback = assembler.assemble("set id now", catalog);
        assertEquals(0, fallback.hits().size());
        assertEquals(0, fallback.candidates().size());
        PlainReferenceAssemblyResult loosened = assembler.assemble("set id now", catalog, 2);
        assertEquals(1, loosened.hits().size());
        assertEquals("set {{ENV:id}} now", loosened.assembledText());
    }

    @Test
    void falseHitRevertRestoresOnlyThatTokenAndIsIdempotent() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("timeout"), List.of("login"), List.of());
        String text = "open login with timeout";
        PlainReferenceAssemblyResult result = assembler.assemble(text, catalog);
        assertEquals(2, result.hits().size());
        String loginHitId = result.hits().get(0).id();
        String reverted = result.textAfterReverting(loginHitId);
        assertEquals("open login with {{ENV:timeout}}", reverted);
        assertEquals(reverted, result.textAfterReverting(loginHitId));
        IllegalArgumentException unknown =
                assertThrows(IllegalArgumentException.class, () -> result.textAfterReverting("nope"));
        assertTrue(unknown.getMessage().contains("nope"));
    }

    @Test
    void blankAndNullTextPassThrough() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("timeout"), List.of(), List.of());
        assertNull(assembler.assemble(null, catalog).assembledText());
        assertEquals("", assembler.assemble("", catalog).assembledText());
    }

    @Test
    void retiredFamilyIsRefusedAtTheDoor() {
        Map<String, List<String>> catalog = Map.of("PACK", List.of("anything"));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> assembler.assemble("anything", catalog));
        assertTrue(refused.getMessage().contains("PACK"));
    }

    @Test
    void blankCatalogSpellingIsRefused() {
        Map<String, List<String>> catalog = Map.of("ENV", List.of(" "));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> assembler.assemble("anything", catalog));
        assertTrue(refused.getMessage().contains("ENV"));
    }

    @Test
    void caseInsensitiveMatchKeepsCatalogSpelling() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("apiToken"), List.of(), List.of());
        PlainReferenceAssemblyResult result = assembler.assemble("wait APITOKEN now", catalog);
        assertEquals(1, result.hits().size());
        ReferenceAssemblyHit hit = result.hits().get(0);
        assertEquals("APITOKEN", hit.rawToken());
        assertEquals("apiToken", hit.canonicalKey());
        assertEquals("{{ENV:apiToken}}", hit.canonical());
    }

    @Test
    void hitsCarryOriginalOffsetsForAudit() {
        Map<String, List<String>> catalog = PlainReferenceAutoAssembler.catalogOf(
                List.of("timeout"), List.of("login"), List.of());
        String text = "open login with timeout";
        PlainReferenceAssemblyResult result = assembler.assemble(text, catalog);
        ReferenceAssemblyHit login = result.hits().get(0);
        assertEquals(text.indexOf("login"), login.start());
        assertEquals(login.start() + "login".length(), login.end());
        assertEquals("DATA:login@" + login.start(), login.id());
        assertFalse(result.candidates().stream().findAny().isPresent());
    }
}
