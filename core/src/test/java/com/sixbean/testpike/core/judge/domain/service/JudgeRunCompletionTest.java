package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RecordInput;
import com.sixbean.testpike.core.judge.api.dto.RubricDimension;
import com.sixbean.testpike.core.judge.api.dto.RubricSaveInput;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RunCreateInput;
import com.sixbean.testpike.core.judge.api.dto.RunView;
import com.sixbean.testpike.core.judge.api.dto.SampleInput;
import com.sixbean.testpike.core.judge.api.dto.SampleView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A run must reach its terminal state on its own: once every sample of the
 * bound eval-set version carries a score, the run closes without any caller
 * asking for it. Before this contract the run stayed in progress forever and
 * the scorecard never became available.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeRunCompletionTest {

    private static final String FIXTURE = "judgeclose.";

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

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbcTemplate.update("DELETE FROM tp_judge_record WHERE run_id IN "
                + "(SELECT id FROM tp_judge_run WHERE target_ref LIKE 'judgeclose-%')");
        jdbcTemplate.update("DELETE FROM tp_judge_run WHERE target_ref LIKE 'judgeclose-%'");
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE '" + FIXTURE + "%'");
        jdbcTemplate.update("DELETE FROM tp_judge_rubric WHERE name LIKE '" + FIXTURE + "%'");
    }

    private RunView fixtureRun(String tag) {
        RubricView rubric = judgeRubricService.save(new RubricSaveInput(FIXTURE + tag,
                "用例生成",  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                List.of(new RubricDimension("相关性", "是否切题", 0.5, List.of()),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                        new RubricDimension("完整性", "覆盖全不全", 0.5, List.of())),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                List.of(), 60, new BigDecimal("0.400"), new BigDecimal("0.600"), 9101L));
        EvalSetVersionView set = judgeSampleService.publish(FIXTURE + tag, List.of(
                new SampleInput("需求A", "用例A", List.of(), "manual", 0),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                new SampleInput("需求B", "用例B", List.of(), "manual", 0)), 9101L);  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
        return judgeRunService.createRun(new RunCreateInput(rubric.id(),
                set.setName(), set.version(), null, "pipeline", "judgeclose-" + tag, null, 9101L));
    }

    private List<SampleView> samples(RunView run) {
        return judgeSampleService.listSamples(run.evalsetName(), run.evalsetVersion());
    }

    private void score(RunView run, SampleView sample, int ruleScore) {
        judgeRecordService.saveScore(new RecordInput(run.id(), sample.id(), ruleScore,
                List.of(), null, null, 120L, 400, List.of()));
    }

    @Test
    void runClosesOnceEverySampleCarriesAScore() {
        RunView run = fixtureRun("full");
        judgeRunService.start(run.id());
        List<SampleView> all = samples(run);

        score(run, all.get(0), 80);
        RunView midway = judgeRunService.detail(run.id());
        assertEquals(1, midway.status(), "one sample of two scored leaves the run in progress");
        assertNull(midway.finishedAt(), "no completion stamp while samples remain unscored");

        score(run, all.get(1), 90);
        RunView closed = judgeRunService.detail(run.id());
        assertEquals(2, closed.status(), "the last missing score closes the run");
        assertNotNull(closed.finishedAt(), "closure stamps the finish time");
    }

    @Test
    void rescoringAfterClosureKeepsTheTerminalState() {
        RunView run = fixtureRun("rescore");
        judgeRunService.start(run.id());
        List<SampleView> all = samples(run);
        score(run, all.get(0), 80);
        score(run, all.get(1), 90);
        String finishedAt = judgeRunService.detail(run.id()).finishedAt();

        score(run, all.get(0), 70);

        RunView again = judgeRunService.detail(run.id());
        assertEquals(2, again.status(), "a correction keeps the run closed");
        assertEquals(finishedAt, again.finishedAt(),
                "the completion stamp is not rewritten by a later correction");
        Integer records = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_judge_record WHERE run_id = ?", Integer.class, run.id());
        assertEquals(2, records, "the correction updates in place rather than adding a row");
    }

    @Test
    void unscoredAndUnstartedRunsStayOpen() {
        RunView run = fixtureRun("pending");
        assertFalse(judgeRunService.convergeIfAllScored(run.id()),
                "a run that never started is not closed by the convergence check");
        assertEquals(0, judgeRunService.detail(run.id()).status());

        judgeRunService.start(run.id());
        assertFalse(judgeRunService.convergeIfAllScored(run.id()),
                "no scored sample yet, so there is nothing to close");
        assertEquals(1, judgeRunService.detail(run.id()).status());

        score(run, samples(run).get(0), 80);
        assertFalse(judgeRunService.convergeIfAllScored(run.id()),
                "a partially scored run stays in progress");
        assertTrue(!judgeRunService.convergeIfAllScored(run.id()),
                "repeated convergence checks stay harmless");
    }
}
