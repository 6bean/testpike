package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RunView;
import com.sixbean.testpike.core.judge.api.dto.TargetComparisonRow;
import com.sixbean.testpike.core.judge.api.dto.TargetComparisonView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Target comparison read face: one row per evaluated target for a single
 * eval-set version, aggregated from the existing scorecard and cost-card
 * primitives. The face never recomputes scores and never re-derives the Welch
 * diff; it only chooses which run represents a target and flags whether the
 * rows may be compared at all.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeTargetComparisonTest {

    private static final String FIXTURE = "judgecmp.";
    private static final String REF_A = "judgecmp-a";
    private static final String REF_B = "judgecmp-b";
    private static final List<String> REF_PREFIXES = List.of("judgecmp-");

    private final JudgeScorecardService judgeScorecardService;

    private final JudgeRunService judgeRunService;

    private final JudgeRunFixtureSupport fixture;

    @Autowired
    JudgeTargetComparisonTest(JudgeScorecardService judgeScorecardService,
                              JudgeRunService judgeRunService,
                              JudgeRubricService judgeRubricService,
                              JudgeSampleService judgeSampleService,
                              JudgeRecordService judgeRecordService,
                              JdbcTemplate jdbcTemplate) {
        this.judgeScorecardService = judgeScorecardService;
        this.judgeRunService = judgeRunService;
        this.fixture = new JudgeRunFixtureSupport(judgeRubricService, judgeSampleService,
                judgeRunService, judgeRecordService, jdbcTemplate);
    }

    @BeforeEach
    void setUp() {
        fixture.clean(FIXTURE, REF_PREFIXES);
    }

    @AfterEach
    void tearDown() {
        fixture.clean(FIXTURE, REF_PREFIXES);
    }

    @Test
    void picksTheNewestCompletedRunPerTarget() {
        RubricView rubric = fixture.rubric(FIXTURE + "main");
        EvalSetVersionView set = fixture.publishSet(FIXTURE + "main");
        RunView runA = fixture.finishedRun(rubric, set, REF_A, 80, 90);
        RunView runB = fixture.finishedRun(rubric, set, REF_B, 60, 70);
        RunView stillRunning = fixture.openRun(rubric, set, REF_A);
        judgeRunService.start(stillRunning.id());

        TargetComparisonView view = judgeScorecardService.compareTargets(set.setName(), set.version());

        assertEquals(2, view.targets().size(),
                "each target contributes exactly one row, the in-progress rerun does not add a second");
        TargetComparisonRow rowA = view.targets().get(0);
        TargetComparisonRow rowB = view.targets().get(1);
        assertEquals(REF_A, rowA.targetRef());
        assertEquals(REF_B, rowB.targetRef());
        assertEquals(runA.id(), rowA.runId(),
                "the newest completed run represents the target, not the newer still-running one");
        assertEquals(runB.id(), rowB.runId());
        assertEquals(85, rowA.avgFinalScore(), "average of 80 and 90");
        assertEquals(65, rowB.avgFinalScore(), "average of 60 and 70");
        assertEquals(judgeRunService.detail(runA.id()).finishedAt(), rowA.finishedAt(),
                "the finish stamp rides along for the row header");
        assertNotNull(rowA.tokensTotal(), "token spend is carried for the cost column");
        assertTrue(rowA.priceConfigured() == (rowA.costPerSample() != null),
                "cost per sample is reported only when a price is configured");
        assertTrue(view.comparable(), "same eval-set version and same rubric means the rows are comparable");
        assertNull(view.comparabilityNote(), "no caveat when the rows are comparable");
    }

    @Test
    void leavesTargetsWithoutACompletedRunOutOfTheView() {
        RubricView rubric = fixture.rubric(FIXTURE + "partial");
        EvalSetVersionView set = fixture.publishSet(FIXTURE + "partial");
        fixture.finishedRun(rubric, set, REF_A, 80, 90);
        RunView pending = fixture.openRun(rubric, set, REF_B);
        judgeRunService.start(pending.id());

        TargetComparisonView view = judgeScorecardService.compareTargets(set.setName(), set.version());

        assertEquals(1, view.targets().size(), "a target with no completed run has nothing to compare");
        assertEquals(REF_A, view.targets().get(0).targetRef());
    }

    @Test
    void flagsRowsScoredUnderDifferentRubricVersionsAsIncomparable() {
        RubricView rubricOne = fixture.rubric(FIXTURE + "shared-one");
        RubricView rubricTwo = fixture.rubric(FIXTURE + "shared-two");
        EvalSetVersionView set = fixture.publishSet(FIXTURE + "mixed");
        fixture.finishedRun(rubricOne, set, REF_A, 80, 90);
        fixture.finishedRun(rubricTwo, set, REF_B, 60, 70);

        TargetComparisonView view = judgeScorecardService.compareTargets(set.setName(), set.version());

        assertEquals(2, view.targets().size());
        assertFalse(view.comparable(),
                "different rubric versions make the scores non-comparable even on one eval-set version");
        assertNotNull(view.comparabilityNote(), "the caveat names what differs");
        assertTrue(view.comparabilityNote().contains(rubricOne.name())
                        || view.comparabilityNote().contains(rubricTwo.name()),
                "the caveat names the conflicting rubrics");
        assertEquals(rubricOne.name(), view.targets().get(0).rubricName(),
                "each row keeps its own rubric identity so the screen can explain the mismatch");
    }

    @Test
    void rejectsIncompleteScopeSelectors() {
        assertThrows(ValidationException.class,
                () -> judgeScorecardService.compareTargets(" ", 1));
        assertThrows(ValidationException.class,
                () -> judgeScorecardService.compareTargets(FIXTURE + "none", null));
    }
}
