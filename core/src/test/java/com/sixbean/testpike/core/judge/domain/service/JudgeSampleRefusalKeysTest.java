package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.SampleInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Eval-set sample refusals (publish, raise from training samples, raise from
 * batch results, harvest from adopted cases, exact-batch rollback, version
 * read) must carry the dictionary key and its positional values so the
 * evaluation workbench can render each sentence in the reader's language.
 * The legacy sentence stays as fallback; only the key transport is new.
 * <p>Real dev-DB run (chain slot env), no mocks; every fixture row uses the
 * refkey- prefixes and is removed before and after each case.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeSampleRefusalKeysTest {

    @Autowired
    private JudgeSampleService judgeSampleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE 'refkey-set.%'");
    }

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

    private static SampleInput sample(String source) {
        return new SampleInput("refkey input", "refkey expected", List.of(), source, 0);
    }

    @Test
    void blankSetNameNamesTheField() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.publish("  ", List.of(sample("manual")), 1L));
        assertRefusalKey(refusal, "judge.sample.set_name_required");
    }

    @Test
    void blankSampleInputNamesTheField() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.publish("refkey-set.blank-input",
                        List.of(new SampleInput("  ", "ex", List.of(), "manual", 0)), 1L));
        assertRefusalKey(refusal, "judge.sample.input_required");
    }

    @Test
    void emptyPublishNamesTheSet() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.publish("refkey-set.empty", List.of(), 1L));
        assertRefusalKey(refusal, "judge.sample.samples_required", "refkey-set.empty");
    }

    @Test
    void unknownOriginNamesTheValue() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.publish("refkey-set.origin", List.of(sample("bogus")), 1L));
        assertRefusalKey(refusal, "judge.sample.origin_unknown", "bogus");
    }

    @Test
    void missingVersionNamesTheSetAndVersion() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.listSamples("refkey-set.absent", 7));
        assertRefusalKey(refusal, "judge.sample.version_missing", "refkey-set.absent", 7);
    }

    @Test
    void emptyTrainingRaiseExplainsTheEntryPoint() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromTrainingSamples("refkey-set.training", List.of(), 1L));
        assertRefusalKey(refusal, "judge.sample.training_samples_required");
    }

    @Test
    void missingTrainingSamplesNameTheIds() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromTrainingSamples("refkey-set.training",
                        List.of(990000001L), 1L));
        assertRefusalKey(refusal, "judge.sample.training_samples_missing", List.of(990000001L));
    }

    @Test
    void emptyBatchRaiseExplainsTheEntryPoint() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromBatchResults("refkey-set.batch", List.of(), 1L));
        assertRefusalKey(refusal, "judge.sample.batch_results_required");
    }

    @Test
    void missingBatchTasksNameTheIds() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromBatchResults("refkey-set.batch",
                        List.of(990000002L), 1L));
        assertRefusalKey(refusal, "judge.sample.tasks_missing", List.of(990000002L));
    }

    @Test
    void emptyAdoptedHarvestExplainsTheEntryPoint() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromAdoptedCases("refkey-set.adopted", List.of(), 1L));
        assertRefusalKey(refusal, "judge.sample.adopted_cases_required");
    }

    @Test
    void missingAdoptedCasesNameTheIds() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.raiseFromAdoptedCases("refkey-set.adopted",
                        List.of(990000003L), 1L));
        assertRefusalKey(refusal, "judge.sample.cases_missing", List.of(990000003L));
    }

    @Test
    void blankGenerationBatchIsRefused() {
        ValidationException refusal = refusal(() ->
                judgeSampleService.removeGenerationBatch("  "));
        assertRefusalKey(refusal, "judge.sample.gen_batch_required");
    }
}
