package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bidirectional self-test for the deterministic variant strategy engine and
 * its registry: every strategy must hit on planted trigger text and stay
 * inert on text without triggers (zero false rewrite), the catalog must fail
 * fast when broken, and unknown or model-driven codes must be refused with
 * guidance that names the offending value and the valid path.
 *
 * <p>All fixture text is written with unicode escapes so this source file
 * stays pure ASCII: the escapes stand for Chinese words ("login", "pure
 * Chinese text", "order query", "system") and full-width Latin/digit forms.
 */
class VariantStrategyEngineTest {

    private static final String CJK_MIXED = "\u767b\u5f55 Login with 2FA \u7cfb\u7edf v2";
    private static final String CJK_ONLY = "\u7eaf\u4e2d\u6587 123!";
    private final VariantStrategyCatalog catalog = new VariantStrategyCatalog();
    private final DeterministicVariantEngine engine = new DeterministicVariantEngine(catalog);

    @Test
    void catalogRegistersSixStrategiesAndFourDeterministicOnes() {
        assertEquals(6, catalog.strategies().size());
        assertEquals(4, catalog.deterministicStrategies().size());
        for (VariantStrategy strategy : catalog.strategies()) {
            assertNotNull(strategy.code());
            assertNotNull(strategy.description());
            if (!strategy.deterministic()) {
                assertNotNull(strategy.enabledKey(),
                        "model-driven strategy must declare its switch key: " + strategy.code());
            }
        }
        assertNotNull(catalog.find("case-variant"));
        assertNotNull(catalog.find("full-half-width"));
        assertNotNull(catalog.find("format-layout"));
        assertNotNull(catalog.find("boundary-shift"));
        assertNotNull(catalog.find("synonym-rewrite"));
        assertNotNull(catalog.find("multi-language"));
        assertNull(catalog.find("no-such-strategy"));
    }

    @Test
    void caseVariantFlipsAsciiLettersOnlyAndIsReversible() {
        VariantOutcome first = engine.expand("case-variant", CJK_MIXED, null);
        assertEquals("\u767b\u5f55 lOGIN WITH 2fa \u7cfb\u7edf V2", first.input());
        VariantOutcome second = engine.expand("case-variant", first.input(), null);
        assertEquals(CJK_MIXED, second.input());
    }

    @Test
    void caseVariantStaysInertWithoutAsciiLetters() {
        VariantOutcome outcome = engine.expand("case-variant", CJK_ONLY, null);
        assertEquals(CJK_ONLY, outcome.input());
    }

    @Test
    void fullHalfWidthMirrorsAsciiToFullWidthAndFoldsBack() {
        VariantOutcome expanded = engine.expand("full-half-width", "Order 42", null);
        assertEquals("\uff2f\uff52\uff44\uff45\uff52\u3000\uff14\uff12", expanded.input());
        assertNotEquals("Order 42", expanded.input());
        VariantOutcome folded = engine.expand("full-half-width", expanded.input(), null);
        assertEquals("Order 42", folded.input());
    }

    @Test
    void fullHalfWidthStaysInertOnCjkOnlyText() {
        VariantOutcome outcome = engine.expand("full-half-width", "\u8ba2\u5355\u67e5\u8be2", null);
        assertEquals("\u8ba2\u5355\u67e5\u8be2", outcome.input());
    }

    @Test
    void formatLayoutCollapsesWhitespaceRunsAndKeepsTokenOrder() {
        VariantOutcome outcome = engine.expand("format-layout",
                "submit\t100  requests\n  now", null);
        assertEquals("submit 100 requests now", outcome.input());
    }

    @Test
    void formatLayoutStaysInertOnSingleSpacedText() {
        VariantOutcome outcome = engine.expand("format-layout", "a b c", null);
        assertEquals("a b c", outcome.input());
    }

    @Test
    void boundaryShiftMovesEveryStandaloneIntegerConsistentlyAcrossBothFields() {
        VariantOutcome outcome = engine.expand("boundary-shift",
                "send 100 requests, allow 20 retries",
                "the limit is 100 requests with 20 retries");
        assertEquals("send 101 requests, allow 21 retries", outcome.input());
        assertEquals("the limit is 101 requests with 21 retries", outcome.expected());
    }

    @Test
    void boundaryShiftStaysInertWithoutStandaloneIntegers() {
        VariantOutcome outcome = engine.expand("boundary-shift",
                "use utf8 for \u767b\u5f55 text", "encoding is utf8");
        assertEquals("use utf8 for \u767b\u5f55 text", outcome.input());
        assertEquals("encoding is utf8", outcome.expected());
    }

    @Test
    void expandRefusesUnknownCodeAndNamesValidCodes() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> engine.expand("no-such-strategy", "text", "expected"));
        assertTrue(failure.getMessage().contains("no-such-strategy"));
        for (VariantStrategy strategy : catalog.deterministicStrategies()) {
            assertTrue(failure.getMessage().contains(strategy.code()),
                    "refusal must list every executable code: " + strategy.code());
        }
    }

    @Test
    void expandRefusesModelDrivenCodeAndPointsToTheJobChannel() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> engine.expand("synonym-rewrite", "text", "expected"));
        assertTrue(failure.getMessage().contains("synonym-rewrite"));
        assertTrue(failure.getMessage().contains("question-generation job channel"),
                "refusal must name the channel that actually runs model-driven strategies");
    }

    @Test
    void catalogFailsFastWhenResourceMissing() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new VariantStrategyCatalog("judge/variant-strategy-no-such-file.json"));
        assertTrue(failure.getMessage().contains("variant-strategy-no-such-file.json"));
    }
}
