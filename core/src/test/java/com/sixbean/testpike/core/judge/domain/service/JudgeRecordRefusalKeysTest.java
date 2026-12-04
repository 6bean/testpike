package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RecordInput;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RunView;
import com.sixbean.testpike.core.judge.api.dto.SampleView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Score-entry and artifact-grant refusals must carry the dictionary key and its
 * positional values so the evaluation workbench can render each sentence in the
 * reader's language. The legacy sentence stays as fallback; only the key
 * transport is new.
 * <p>Real dev-DB run (chain slot env), no mocks; every fixture row uses the
 * refkeyrec- prefixes and is removed before and after each case.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeRecordRefusalKeysTest {

    @Autowired
    private JudgeRecordService judgeRecordService;

    @Autowired
    private JudgeRunService judgeRunService;

    @Autowired
    private JudgeRubricService judgeRubricService;

    @Autowired
    private JudgeSampleService judgeSampleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JudgeRunFixtureSupport fixture;

    private long stamp;

    @BeforeEach
    void setUp() {
        fixture = new JudgeRunFixtureSupport(judgeRubricService, judgeSampleService,
                judgeRunService, judgeRecordService, jdbcTemplate);
        stamp = System.nanoTime();
        clean();
    }

    @AfterEach
    void clean() {
        fixture.clean("refkeyrec-set." + stamp, List.of("refkeyrec-run-" + stamp));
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

    private RunView openRun() {
        RubricView rubric = fixture.rubric("refkeyrec-set." + stamp);
        EvalSetVersionView set = fixture.publishSet("refkeyrec-set." + stamp);
        return fixture.openRun(rubric, set, "refkeyrec-run-" + stamp);
    }

    private RecordInput input(Long runId, Long sampleId, Integer ruleScore,
                              Map<String, Double> llmScores) {
        return new RecordInput(runId, sampleId, ruleScore, List.of(), llmScores,
                null, 120L, 400, List.of());
    }

    @Test
    void scoreWithoutRunNamesTheRunParameter() {
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(null, 1L, 90, null)));
        assertRefusalKey(refusal, "judge.record.run_id_required");
    }

    @Test
    void scoreOnMissingRunNamesTheId() {
        long missingRunId = 987654321L;
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(missingRunId, 1L, 90, null)));
        assertRefusalKey(refusal, "judge.record.run_not_found", missingRunId);
    }

    @Test
    void scoreWithoutSampleNamesTheSampleParameter() {
        RunView run = openRun();
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(run.id(), null, 90, null)));
        assertRefusalKey(refusal, "judge.record.sample_id_required");
    }

    @Test
    void scoreWithForeignSampleNamesTheRunBinding() {
        RunView run = openRun();
        long foreignSampleId = 987654322L;
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(run.id(), foreignSampleId, 90, null)));
        assertRefusalKey(refusal, "judge.record.sample_not_in_run",
                foreignSampleId, run.evalsetName(), run.evalsetVersion());
    }

    @Test
    void scoreWithoutAnyBasisNamesTheRuleAndLlmPair() {
        RunView run = openRun();
        Long sampleId = judgeSampleService
                .listSamples(run.evalsetName(), run.evalsetVersion()).get(0).id();
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(run.id(), sampleId, null, null)));
        assertRefusalKey(refusal, "judge.record.score_basis_required");
    }

    @Test
    void ruleScoreOutsideRangeCarriesTheValue() {
        RunView run = openRun();
        Long sampleId = judgeSampleService
                .listSamples(run.evalsetName(), run.evalsetVersion()).get(0).id();
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(run.id(), sampleId, 150, null)));
        assertRefusalKey(refusal, "judge.record.rule_score_range", 150);
    }

    @Test
    void dimensionScoreOutsideRangeCarriesNameAndValue() {
        RunView run = openRun();
        Long sampleId = judgeSampleService
                .listSamples(run.evalsetName(), run.evalsetVersion()).get(0).id();
        // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
        Map<String, Double> llmScores = Map.of("相关性", 150.0);
        ValidationException refusal = refusal(() -> judgeRecordService.saveScore(
                input(run.id(), sampleId, null, llmScores)));
        // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
        assertRefusalKey(refusal, "judge.record.dimension_score_range", "相关性", 150.0);
    }

    @Test
    void artifactGrantWithoutRunNamesTheId() {
        ValidationException refusal = refusal(() ->
                judgeRecordService.artifactGrant(0L, 1L));
        assertRefusalKey(refusal, "judge.record.run_id_invalid", 0L);
    }

    @Test
    void artifactGrantWithoutSampleNamesTheId() {
        ValidationException refusal = refusal(() ->
                judgeRecordService.artifactGrant(1L, 0L));
        assertRefusalKey(refusal, "judge.record.sample_id_invalid", 0L);
    }
}
