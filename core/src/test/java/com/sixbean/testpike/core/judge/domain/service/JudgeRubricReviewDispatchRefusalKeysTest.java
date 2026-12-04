package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.JudgeReviewInput;
import com.sixbean.testpike.core.judge.api.dto.RubricDimension;
import com.sixbean.testpike.core.judge.api.dto.RubricSaveInput;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Review, rubric and dispatch refusals must carry the dictionary key and its
 * positional values so the evaluation workbench renders each sentence in the
 * reader's language. The legacy sentence stays as fallback; only the key
 * transport is new.
 * <p>Real dev-DB run (chain slot env), no mocks; the cases below stop before
 * any write, so no fixture rows are created.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeRubricReviewDispatchRefusalKeysTest {

    @Autowired
    private JudgeReviewService judgeReviewService;

    @Autowired
    private JudgeRubricService judgeRubricService;

    @Autowired
    private JudgeDispatchService judgeDispatchService;

    private static ValidationException refusal(Runnable action) {
        return assertThrows(ValidationException.class, action::run);
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    private static RubricSaveInput rubric(String name, String domain,
                                          List<RubricDimension> dimensions, int passScore,
                                          BigDecimal wRule, BigDecimal wLlm) {
        return new RubricSaveInput(name, domain, dimensions, List.of(), passScore,
                wRule, wLlm, 1L);
    }

    private static List<RubricDimension> oneDimension(String name, Double weight) {
        return List.of(new RubricDimension(name, "definition", weight, List.of()));
    }

    @Test
    void reviewWithoutRecordNamesTheRecordParameter() {
        ValidationException refusal = refusal(() -> judgeReviewService.recordReview(
                new JudgeReviewInput(null, 1L, null, 90, null)));
        assertRefusalKey(refusal, "judge.review.record_id_required");
    }

    @Test
    void reviewWithoutReviewerNamesTheReviewerParameter() {
        ValidationException refusal = refusal(() -> judgeReviewService.recordReview(
                new JudgeReviewInput(1L, null, null, 90, null)));
        assertRefusalKey(refusal, "judge.review.reviewer_required");
    }

    @Test
    void reviewScoreOutsideRangeCarriesTheValue() {
        ValidationException refusal = refusal(() -> judgeReviewService.recordReview(
                new JudgeReviewInput(1L, 1L, null, 150, null)));
        assertRefusalKey(refusal, "judge.review.score_range", 150);
    }

    @Test
    void reviewListWithoutRecordNamesTheRecordParameter() {
        ValidationException refusal = refusal(() -> judgeReviewService.listReviews(null));
        assertRefusalKey(refusal, "judge.review.list_record_id_required");
    }

    @Test
    void queueWithNegativePageCarriesTheValue() {
        ValidationException refusal = refusal(() -> judgeReviewService.reviewQueue(null, -1, 10));
        assertRefusalKey(refusal, "judge.review.page_negative", -1);
    }

    @Test
    void queueWithOutOfRangeSizeCarriesTheBounds() {
        ValidationException refusal = refusal(() -> judgeReviewService.reviewQueue(null, 0, 0));
        assertNotNull(refusal.refusalKey());
        assertEquals("judge.review.page_size_range", refusal.refusalKey().key());
        assertEquals(2, refusal.refusalKey().params().length);
        assertEquals(0, refusal.refusalKey().params()[1]);
    }

    @Test
    void rubricWithoutNameNamesTheField() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("  ", "domain", oneDimension("d1", 0.5), 80,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.name_required");
    }

    @Test
    void rubricWithoutDomainNamesTheField() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", " ", oneDimension("d1", 0.5), 80,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.domain_required");
    }

    @Test
    void rubricWithoutDimensionsNamesTheField() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", "domain", List.of(), 80,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.dimensions_required");
    }

    @Test
    void rubricDimensionWithoutNameNamesTheField() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", "domain", oneDimension(" ", 0.5), 80,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.dimension_name_required");
    }

    @Test
    void rubricDimensionWeightOutsideRangeCarriesNameAndValue() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", "domain", oneDimension("accuracy", 1.5), 80,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.dimension_weight_range", "accuracy", 1.5);
    }

    @Test
    void rubricPassScoreOutsideRangeCarriesTheValue() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", "domain", oneDimension("d1", 0.5), 150,
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.pass_score_range", 150);
    }

    @Test
    void rubricWeightOutsideRangeCarriesTheLabel() {
        ValidationException refusal = refusal(() -> judgeRubricService.save(
                rubric("rubric-refkey", "domain", oneDimension("d1", 0.5), 80,
                        BigDecimal.valueOf(1.5), BigDecimal.valueOf(0.5))));
        assertRefusalKey(refusal, "judge.rubric.weight_range",
                "规则权重", BigDecimal.valueOf(1.5));
    }

    @Test
    void cloneOfMissingVersionNamesTheId() {
        long missingId = 987654321L;
        ValidationException refusal = refusal(() -> judgeRubricService.cloneVersion(missingId, 1L));
        assertRefusalKey(refusal, "judge.rubric.clone_source_not_found", missingId);
    }

    @Test
    void dispatchOnMissingRunNamesTheId() {
        long missingRunId = 987654322L;
        ValidationException refusal = refusal(() -> judgeDispatchService.dispatch(missingRunId, null));
        assertRefusalKey(refusal, "judge.dispatch.run_not_found", missingRunId);
    }
}
