package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RunCreateInput;
import com.sixbean.testpike.core.judge.api.dto.RunView;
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
 * Judge-run refusals (create, list, version comparison, state transitions)
 * must carry the dictionary key and its positional values so the evaluation
 * workbench can render each sentence in the reader's language. The sentence
 * text stays the legacy fallback; only the key transport is new.
 * <p>Real dev-DB run (chain slot env), no mocks; every fixture row uses the
 * refkey- prefixes and is removed in @BeforeEach and @AfterEach.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeRunRefusalKeysTest {

    @Autowired
    private JudgeRunService judgeRunService;

    @Autowired
    private JudgeRubricService judgeRubricService;

    @Autowired
    private JudgeSampleService judgeSampleService;

    @Autowired
    private JudgeRecordService judgeRecordService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JudgeRunFixtureSupport fixture;

    private long stamp;

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbcTemplate.update("DELETE FROM tp_judge_record WHERE run_id IN "
                + "(SELECT id FROM tp_judge_run WHERE target_ref LIKE 'refkey-run-%')");
        jdbcTemplate.update("DELETE FROM tp_judge_run WHERE target_ref LIKE 'refkey-run-%'");
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE 'refkey-set.%'");
        jdbcTemplate.update("DELETE FROM tp_judge_rubric WHERE name LIKE 'refkey-rubric.%'");
    }

    @BeforeEach
    void setUp() {
        fixture = new JudgeRunFixtureSupport(judgeRubricService, judgeSampleService,
                judgeRunService, judgeRecordService, jdbcTemplate);
        stamp = System.nanoTime();
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                        Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    private RubricView newRubric() {
        return fixture.rubric("refkey-rubric." + stamp);
    }

    private EvalSetVersionView newSet() {
        return fixture.publishSet("refkey-set." + stamp);
    }

    @Test
    void createRunWithoutRubricIdCarriesKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(null, "refkey-set",
                        1, null, "pipeline", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.rubric_required");
    }

    @Test
    void createRunWithUnknownRubricCarriesKeyAndId() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(987654321L, "refkey-set",
                        1, null, "pipeline", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.rubric_missing", 987654321L);
    }

    @Test
    void createRunWithUnknownTargetTypeCarriesKeyAndValue() {
        RubricView rubric = newRubric();
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(rubric.id(), "refkey-set",
                        1, null, "bogus", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.target_type_invalid", "bogus");
    }

    @Test
    void createRunWithoutTargetRefCarriesKey() {
        RubricView rubric = newRubric();
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(rubric.id(), "refkey-set",
                        1, null, "pipeline", " ", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.target_ref_required");
    }

    @Test
    void createRunWithoutEvalsetNameCarriesKey() {
        RubricView rubric = newRubric();
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(rubric.id(), " ",
                        1, null, "pipeline", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.evalset_required");
    }

    @Test
    void createRunWithoutEvalsetVersionCarriesKey() {
        RubricView rubric = newRubric();
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(rubric.id(), "refkey-set",
                        null, null, "pipeline", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.evalset_version_required");
    }

    @Test
    void createRunWithStaleDigestCarriesKeyAndBothValues() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet();
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.createRun(new RunCreateInput(rubric.id(), set.setName(),
                        set.version(), "stale-digest", "pipeline", "refkey-run-a", null, 9101L)));
        assertRefusalKey(refusal, "judge.run.digest_mismatch", "stale-digest", set.snapshotDigest());
    }

    @Test
    void listRunsRejectsZeroPageWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listRuns(null, null, 0, 20));
        assertRefusalKey(refusal, "judge.run.page_invalid", 0);
    }

    @Test
    void listRunsRejectsOversizePageWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listRuns(null, null, 1, 500));
        assertRefusalKey(refusal, "judge.run.size_invalid", 500, 200);
    }

    @Test
    void listRunsRejectsUnknownStatusWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listRuns(null, 9, 1, 20));
        assertRefusalKey(refusal, "judge.run.status_invalid", 9);
    }

    @Test
    void versionComparisonRequiresEvalsetNameWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listVersionRuns(" ", 1, 10));
        assertRefusalKey(refusal, "judge.run.list_evalset_required");
    }

    @Test
    void versionComparisonRequiresVersionWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listVersionRuns("refkey-set", null, 10));
        assertRefusalKey(refusal, "judge.run.list_version_required");
    }

    @Test
    void versionComparisonRejectsOversizeLimitWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.listVersionRuns("refkey-set", 1, 500));
        assertRefusalKey(refusal, "judge.run.limit_invalid", 500, 200);
    }

    @Test
    void transitionOnMissingRunCarriesKeyAndId() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.start(987654321L));
        assertRefusalKey(refusal, "judge.run.not_found", 987654321L);
    }

    @Test
    void secondStartCarriesKeyAndStateName() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet();
        RunView run = fixture.openRun(rubric, set, "refkey-run-start");
        judgeRunService.start(run.id());
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.start(run.id()));
        assertRefusalKey(refusal, "judge.run.start_denied", "跑批中");  // no-cjk-keep: state label is the interpolated value
    }

    @Test
    void finishingPendingRunCarriesKeyAndStateName() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet();
        RunView run = fixture.openRun(rubric, set, "refkey-run-finish");
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeRunService.finish(run.id(), true));
        assertRefusalKey(refusal, "judge.run.finish_denied", "待跑");  // no-cjk-keep: state label is the interpolated value
    }
}
