package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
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
 * Scorecard, trend and run-diff refusals must carry the dictionary key and its
 * positional values so the evaluation workbench can render each sentence in the
 * reader's language. The legacy sentence stays as fallback; only the key
 * transport is new.
 * <p>Real dev-DB run (chain slot env), no mocks; every fixture row uses the
 * refkey- prefixes and is removed before and after each case.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeScorecardRefusalKeysTest {

    @Autowired
    private JudgeScorecardService judgeScorecardService;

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
    void setUp() {
        fixture = new JudgeRunFixtureSupport(judgeRubricService, judgeSampleService,
                judgeRunService, judgeRecordService, jdbcTemplate);
        stamp = System.nanoTime();
        clean();
    }

    @AfterEach
    void clean() {
        fixture.clean("refkey-set." + stamp, List.of("refkey-run-" + stamp));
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

    private RubricView newRubric() {
        return fixture.rubric("refkey-set." + stamp);
    }

    private EvalSetVersionView newSet(String suffix) {
        return fixture.publishSet("refkey-set." + stamp + "." + suffix);
    }

    @Test
    void scorecardWithoutRunNamesTheRunParameter() {
        ValidationException refusal = refusal(() -> judgeScorecardService.scorecard(null));
        assertRefusalKey(refusal, "judge.scorecard.run_id_required");
    }

    @Test
    void scorecardWithUnknownRunNamesTheId() {
        ValidationException refusal = refusal(() -> judgeScorecardService.scorecard(987654321L));
        assertRefusalKey(refusal, "judge.scorecard.run_not_found", 987654321L,  // no-cjk-keep: user-facing consumer label
                "评分卡");  // no-cjk-keep: user-facing consumer label
    }

    @Test
    void targetComparisonWithoutSetNameCarriesKey() {
        ValidationException refusal = refusal(() ->
                judgeScorecardService.compareTargets("  ", 1));
        assertRefusalKey(refusal, "judge.run.list_evalset_required");
    }

    @Test
    void targetComparisonWithoutVersionCarriesKey() {
        ValidationException refusal = refusal(() ->
                judgeScorecardService.compareTargets("refkey-set." + stamp, null));
        assertRefusalKey(refusal, "judge.run.list_version_required");
    }

    @Test
    void trendWithoutRubricFamilyNamesTheField() {
        ValidationException refusal = refusal(() ->
                judgeScorecardService.trend("  ", "domain", 10));
        assertRefusalKey(refusal, "judge.scorecard.text_required",  // no-cjk-keep: user-facing field label
                "评分标准族名");  // no-cjk-keep: user-facing field label
    }

    @Test
    void trendWithOversizedLimitNamesTheRange() {
        ValidationException refusal = refusal(() ->
                judgeScorecardService.trend("refkey-rubric", "domain", 999));
        assertRefusalKey(refusal, "judge.scorecard.trend_limit_invalid", 999, 200);
    }

    @Test
    void diffOfOneRunAgainstItselfIsRefused() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet("same");
        RunView run = fixture.openRun(rubric, set, "refkey-run-" + stamp + "-self");

        ValidationException failure = refusal(() ->
                judgeScorecardService.diffRuns(run.id(), run.id(), 1, 10));
        assertRefusalKey(failure, "judge.scorecard.runs_identical", run.id());
    }

    @Test
    void diffAcrossDifferentEvalSetsNamesBothSides() {
        RubricView rubric = newRubric();
        EvalSetVersionView setA = newSet("a");
        EvalSetVersionView setB = newSet("b");
        RunView runA = fixture.openRun(rubric, setA, "refkey-run-" + stamp + "-a");
        RunView runB = fixture.openRun(rubric, setB, "refkey-run-" + stamp + "-b");

        ValidationException failure = refusal(() ->
                judgeScorecardService.diffRuns(runA.id(), runB.id(), 1, 10));
        assertRefusalKey(failure, "judge.scorecard.evalset_mismatch",
                runA.id(), setA.setName(), setA.version(),
                runB.id(), setB.setName(), setB.version());
    }

    @Test
    void diffWithPageBelowOneCarriesKey() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet("page");
        RunView runA = fixture.openRun(rubric, set, "refkey-run-" + stamp + "-p1");
        RunView runB = fixture.openRun(rubric, set, "refkey-run-" + stamp + "-p2");

        ValidationException failure = refusal(() ->
                judgeScorecardService.diffRuns(runA.id(), runB.id(), 0, 10));
        assertRefusalKey(failure, "judge.run.page_invalid", 0);
    }

    @Test
    void diffWithOversizedPageCarriesKey() {
        RubricView rubric = newRubric();
        EvalSetVersionView set = newSet("size");
        RunView runA = fixture.openRun(rubric, set, "refkey-run-" + stamp + "-s1");
        RunView runB = fixture.openRun(rubric, set, "refkey-run-" + stamp + "-s2");

        ValidationException failure = refusal(() ->
                judgeScorecardService.diffRuns(runA.id(), runB.id(), 1, 999));
        assertRefusalKey(failure, "judge.run.size_invalid", 999, 200);
    }
}
