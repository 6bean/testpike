package com.sixbean.testpike.api.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locale tracks for the MCP in-session confirmation receipt copy
 * : the next-step sentence returned to external agents must follow the
 * request UI locale (X-Locale), never a mixed hard-coded track. The tool
 * name itself stays unchanged in both tracks because it is an identifier.
 */
class McpReceiptCopyTest {

    @Test
    void englishTrackReceiptNamesTheConfirmToolAndStaysEnglish() {
        String copy = McpReceiptCopy.sessionConfirmNextStep("en-US");
        assertTrue(copy.contains("mcp.review.confirm"),
                "the callable tool name must survive the language switch");
        assertTrue(copy.startsWith("Call mcp.review.confirm"),
                "english track expected: " + copy);
        assertNoCjk(copy);
    }

    @Test
    void chineseTrackReceiptKeepsTheExistingSentenceShape() {
        String copy = McpReceiptCopy.sessionConfirmNextStep("zh-CN");
        assertTrue(copy.contains("mcp.review.confirm"));
        assertTrue(copy.contains("\u4f1a\u8bdd\u5185"), "chinese track expected: " + copy);
    }

    @Test
    void unknownTagFallsBackToTheChineseDefaultThroughTheSingleRule() {
        assertEquals(McpReceiptCopy.sessionConfirmNextStep("zh-CN"),
                McpReceiptCopy.sessionConfirmNextStep("fr-FR"));
        assertEquals(McpReceiptCopy.sessionConfirmNextStep("zh-CN"),
                McpReceiptCopy.sessionConfirmNextStep(null));
    }

    @Test
    void executedOutcomeFollowsTheRequestLanguageAndCarriesTheDraftSummary() {
        String english = McpReceiptCopy.confirmOutcome(McpReceiptCopy.KEY_EXECUTED,
                List.of("draft A"), null, "en-US");
        assertEquals("Executed as drafted: draft A", english);
        assertNoCjk(english);

        String chinese = McpReceiptCopy.confirmOutcome(McpReceiptCopy.KEY_EXECUTED,
                List.of("draft A"), null, "zh-CN");
        assertEquals("\u5df2\u6309\u8349\u6848\u6267\u884c\uff1adraft A", chinese);
    }

    @Test
    void rejectedOutcomeFollowsTheRequestLanguageAndKeepsTheZeroWriteWording() {
        String english = McpReceiptCopy.confirmOutcome(McpReceiptCopy.KEY_REJECTED,
                List.of("draft B"), null, "en-US");
        assertEquals("Draft rejected, nothing changed: draft B", english);
        assertNoCjk(english);

        String chinese = McpReceiptCopy.confirmOutcome(McpReceiptCopy.KEY_REJECTED,
                List.of("draft B"), null, "zh-CN");
        assertEquals("\u5df2\u62d2\u7edd\u8be5\u8349\u6848\uff0c\u672a\u505a\u4efb\u4f55\u53d8\u66f4\uff1adraft B",
                chinese);
    }

    @Test
    void unkeyedOrUnknownOutcomeKeepsTheBackendSentenceUntouched() {
        assertEquals("backend sentence", McpReceiptCopy.confirmOutcome(null, List.of(),
                "backend sentence", "en-US"));
        assertEquals("backend sentence", McpReceiptCopy.confirmOutcome("errors.other.shape",
                List.of("x"), "backend sentence", "zh-CN"));
    }

    private static void assertNoCjk(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            assertTrue(c < 0x4E00 || c > 0x9FFF, "non-ascii char in english track: " + c);
        }
    }
}
