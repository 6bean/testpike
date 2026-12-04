package com.sixbean.testpike.aiservice.knowledge.domain.component;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tokenizer.TokenCountEstimator;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KnowledgeContentChunker contract (KB-REBUILD-SPLIT): every returned chunk
 * fits the token budget, the split is lossless at overlap 0, boundary priority
 * prefers lines then sentences then hard cuts, and the result is deterministic.
 */
class KnowledgeContentChunkerTest {

    private final KnowledgeContentChunker chunker = new KnowledgeContentChunker();
    private final TokenCountEstimator estimator =
            new org.springframework.ai.tokenizer.JTokkitTokenCountEstimator();

    private void assertBudget(List<String> chunks, int maxTokens) {
        for (String chunk : chunks) {
            assertTrue(estimator.estimate(chunk) <= maxTokens,
                    "chunk over budget: " + estimator.estimate(chunk) + " > " + maxTokens);
        }
    }

    @Test
    void contentWithinBudgetReturnsSingleIdenticalChunk() {
        String text = "short ledger row content\nsecond line\n";
        assertEquals(List.of(text), chunker.split(text, 7000, 0));
    }

    @Test
    void blankAndNullInputAreSafe() {
        assertEquals(List.of(""), chunker.split(null, 100, 0));
        assertEquals(List.of("   "), chunker.split("   ", 100, 0));
    }

    @Test
    void lineBoundariesStayIntactAndConcatenationIsLossless() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            sb.append("line ").append(i).append(" knowledge segment payload text block body\n");
        }
        String content = sb.toString();
        List<String> chunks = chunker.split(content, 300, 0);
        assertTrue(chunks.size() > 1, "over-budget content must split");
        assertBudget(chunks, 300);
        assertEquals(content, String.join("", chunks), "lossless concatenation");
        for (String chunk : chunks) {
            assertTrue(chunk.isEmpty() || chunk.charAt(chunk.length() - 1) == '\n',
                    "line-packed chunks end on a newline boundary");
        }
    }

    @Test
    void sentenceTerminatorsArePreferredOverHardCuts() {
        String content = "接口命名规范要求统一风格。".repeat(3000);
        List<String> chunks = chunker.split(content, 400, 0);
        assertBudget(chunks, 400);
        assertEquals(content, String.join("", chunks));
        for (int i = 0; i < chunks.size() - 1; i++) {
            assertTrue(chunks.get(i).endsWith("。"),
                    "chunk " + i + " ends at a sentence boundary: [" + tail(chunks.get(i)) + "]");
        }
    }

    @Test
    void separatorFreeRunIsHardCutIntoBudgetedPieces() {
        String content = "知".repeat(50000);
        List<String> chunks = chunker.split(content, 1000, 0);
        assertBudget(chunks, 1000);
        assertEquals(content, String.join("", chunks));
    }

    @Test
    void splitIsDeterministicForRepeatedRuns() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("row ").append(i).append(" 内容 mixed english and 中文 payload.\n");
        }
        String content = sb.toString();
        assertEquals(chunker.split(content, 250, 0), chunker.split(content, 250, 0));
    }

    @Test
    void overlapCarryRespectsBudgetAndKeepsCoverage() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            sb.append("line ").append(i).append(" knowledge segment payload text block body\n");
        }
        String content = sb.toString();
        List<String> chunks = chunker.split(content, 300, 40);
        assertBudget(chunks, 300);
        // every original line appears in at least one chunk despite the carry
        for (int i = 0; i < 300; i += 37) {
            String probe = "line " + i + " knowledge segment payload text block body\n";
            assertTrue(chunks.stream().anyMatch(c -> c.contains(probe)), "line lost: " + probe);
        }
        // each follow-up chunk opens inside its predecessor (overlap carry region):
        // the first 40 characters of the next chunk come from the previous chunk's tail
        for (int i = 0; i + 1 < chunks.size(); i++) {
            String head = chunks.get(i + 1).substring(0, Math.min(40, chunks.get(i + 1).length()));
            assertTrue(chunks.get(i).contains(head),
                    "overlap carry missing between chunk " + i + " and " + (i + 1));
        }
    }

    @Test
    void guardShapedOversizedContentSplitsUnderStoreCap() {
        // same shape as KnowledgeReconcileOversizeGuardTest: ≈24k tokens of filler
        String content = ("knowledge segment payload text block ").repeat(4000);
        List<String> chunks = chunker.split(content, 7000, 0);
        assertTrue(chunks.size() > 1);
        assertBudget(chunks, 7000);
        assertEquals(content, String.join("", chunks));
    }

    private static String tail(String s) {
        return s.substring(Math.max(0, s.length() - 12));
    }
}
