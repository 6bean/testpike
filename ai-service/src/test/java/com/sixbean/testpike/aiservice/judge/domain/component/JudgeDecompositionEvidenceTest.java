package com.sixbean.testpike.aiservice.judge.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the evidence-decomposed judging template: each rubric assertion is
 * split into atomic sub-questions, every sub-question must carry a verbatim anchor
 * quoted from the evaluated material, and the assembled evidence table travels with
 * the verdict so the record can persist it.
 */
class JudgeDecompositionEvidenceTest {

    private static final String DIMENSION = "step-completeness";

    private static final String EVIDENCE = "login returns token; verify status 200";

    private final JudgePromptComposer composer = new JudgePromptComposer();

    private final JudgeLlmVerdictParser parser =
            new JudgeLlmVerdictParser(new com.fasterxml.jackson.databind.ObjectMapper());

    private Map<String, Object> decomposedRubric() {
        return Map.of(
                "verdictTemplate", JudgeRubricTemplate.DECOMPOSED_EVIDENCE,
                "dimensions", List.of(Map.of(
                        "name", DIMENSION,
                        "definition", "covers login, order and verify steps",
                        "anchorExamples", List.of("login"))));
    }

    private Map<String, Object> directRubric() {
        return Map.of("dimensions", List.of(Map.of(
                "name", DIMENSION,
                "definition", "covers login, order and verify steps")));
    }

    @Test
    void decomposedTemplateIsDetectedFromRubricSnapshot() {
        assertTrue(JudgeRubricTemplate.decomposed(decomposedRubric()));
        assertFalse(JudgeRubricTemplate.decomposed(directRubric()));
        assertFalse(JudgeRubricTemplate.decomposed(null));
    }

    @Test
    void composedPromptAsksForAtomicSubQuestionsWithVerbatimAnchors() {
        String prompt = composer.compose(decomposedRubric(), "requirement A", "output A", List.of())
                .get(1).content();
        assertTrue(prompt.contains("subquestions"));
        assertTrue(prompt.contains("atomic"));
        assertTrue(prompt.contains("verbatim"));

        String directPrompt = composer.compose(directRubric(), "requirement A", "output A", List.of())
                .get(1).content();
        assertFalse(directPrompt.contains("subquestions"));
    }

    @Test
    void groundedSubQuestionsYieldScoreAndEvidenceTableRows() {
        String reply = "{\"dimensions\":[{\"name\":\"" + DIMENSION + "\",\"score\":88,"
                + "\"reason\":\"all three steps present\",\"subquestions\":["
                + "{\"question\":\"does it contain the login step\",\"answer\":\"yes\","
                + "\"anchor\":\"login returns token\"},"
                + "{\"question\":\"does it contain the verify step\",\"answer\":\"yes\","
                + "\"anchor\":\"verify status\"}]}]}";
        JudgeVerdict verdict = parser.parse(reply, List.of(DIMENSION), EVIDENCE, true);
        assertEquals(88.0, verdict.llmScores().get(DIMENSION), 1e-9);
        assertTrue(verdict.orphanDimensions().isEmpty());
        assertEquals(2, verdict.evidenceTable().size());
        JudgeEvidenceRow first = verdict.evidenceTable().get(0);
        assertEquals(DIMENSION, first.dimension());
        assertEquals("does it contain the login step", first.question());
        assertEquals("login returns token", first.anchor());
        assertTrue(first.grounded());
    }

    @Test
    void ungroundedSubQuestionAnchorDropsTheDimensionScore() {
        String reply = "{\"dimensions\":[{\"name\":\"" + DIMENSION + "\",\"score\":88,"
                + "\"reason\":\"all three steps present\",\"subquestions\":["
                + "{\"question\":\"does it contain the login step\",\"answer\":\"yes\","
                + "\"anchor\":\"login returns token\"},"
                + "{\"question\":\"does it contain the verify step\",\"answer\":\"yes\","
                + "\"anchor\":\"a fabricated sentence that is absent\"}]}]}";
        JudgeVerdict verdict = parser.parse(reply, List.of(DIMENSION), EVIDENCE, true);
        assertFalse(verdict.llmScores().containsKey(DIMENSION));
        assertEquals(List.of(DIMENSION), verdict.orphanDimensions());
        assertEquals(2, verdict.evidenceTable().size());
        assertFalse(verdict.evidenceTable().get(1).grounded());
    }

    @Test
    void decomposedDimensionWithoutSubQuestionsIsRejected() {
        String reply = "{\"dimensions\":[{\"name\":\"" + DIMENSION + "\",\"score\":88,"
                + "\"reason\":\"all three steps present\"}]}";
        assertThrows(ServiceException.class,
                () -> parser.parse(reply, List.of(DIMENSION), "login returns token", true),
                "decomposed dimension must carry sub-questions");
    }

    @Test
    void directScoreReplyStillParsesWithoutEvidenceTable() {
        String reply = "{\"dimensions\":[{\"name\":\"" + DIMENSION + "\",\"score\":77,"
                + "\"reason\":\"acceptable\",\"anchor\":\"login returns token\"}]}";
        JudgeVerdict verdict = parser.parse(reply, List.of(DIMENSION), "login returns token");
        assertEquals(77.0, verdict.llmScores().get(DIMENSION), 1e-9);
        assertTrue(verdict.evidenceTable().isEmpty());
    }
}
