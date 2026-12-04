package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.RecordInput;
import com.sixbean.testpike.core.judge.api.dto.RubricDimension;
import com.sixbean.testpike.core.judge.api.dto.RubricSaveInput;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RunCreateInput;
import com.sixbean.testpike.core.judge.api.dto.RunView;
import com.sixbean.testpike.core.judge.api.dto.SampleInput;
import com.sixbean.testpike.core.judge.api.dto.SampleView;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

/**
 * Shared fixture builder for the judge read faces: creates a rubric version, an
 * eval-set version with two samples, a run against them, and the scores that
 * drive the run to its terminal state. Composition, not inheritance — test
 * classes construct it with the beans they already autowire, so the same setup
 * lives in exactly one place.
 */
class JudgeRunFixtureSupport {

    private final JudgeRubricService rubricService;
    private final JudgeSampleService sampleService;
    private final JudgeRunService runService;
    private final JudgeRecordService recordService;
    private final JdbcTemplate jdbcTemplate;

    JudgeRunFixtureSupport(JudgeRubricService rubricService, JudgeSampleService sampleService,
                           JudgeRunService runService, JudgeRecordService recordService,
                           JdbcTemplate jdbcTemplate) {
        this.rubricService = rubricService;
        this.sampleService = sampleService;
        this.runService = runService;
        this.recordService = recordService;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Removes every row a fixture prefix created, so each test starts from a
     * clean slate regardless of how the previous one ended.
     */
    void clean(String setPrefix, List<String> runRefPrefixes) {
        for (String runRefPrefix : runRefPrefixes) {
            jdbcTemplate.update("DELETE FROM tp_judge_record WHERE run_id IN "
                    + "(SELECT id FROM tp_judge_run WHERE target_ref LIKE ?)", runRefPrefix + "%");
            jdbcTemplate.update("DELETE FROM tp_judge_run WHERE target_ref LIKE ?", runRefPrefix + "%");
        }
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE ?", setPrefix + "%");
        jdbcTemplate.update("DELETE FROM tp_judge_rubric WHERE name LIKE ?", setPrefix + "%");
    }

    RubricView rubric(String name) {
        return rubricService.save(new RubricSaveInput(name,
                "用例生成",  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                List.of(new RubricDimension("相关性", "是否切题", 0.5, List.of()),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                        new RubricDimension("完整性", "覆盖全不全", 0.5, List.of())),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                List.of(), 60, new BigDecimal("0.400"), new BigDecimal("0.600"), 9101L));
    }

    EvalSetVersionView publishSet(String setName) {
        return sampleService.publish(setName, List.of(
                new SampleInput("需求A", "用例A", List.of(), "manual", 0),  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
                new SampleInput("需求B", "用例B", List.of(), "manual", 0)), 9101L);  // no-cjk-keep: judge eval corpus fixture (R79 business-content exemption)
    }

    RunView openRun(RubricView rubric, EvalSetVersionView set, String targetRef) {
        return runService.createRun(new RunCreateInput(rubric.id(), set.setName(),
                set.version(), null, "pipeline", targetRef, null, 9101L));
    }

    void scoreAll(RunView run, int first, int second) {
        List<SampleView> samples = sampleService.listSamples(run.evalsetName(), run.evalsetVersion());
        recordService.saveScore(new RecordInput(run.id(), samples.get(0).id(), first,
                List.of(), null, null, 120L, 400, List.of()));
        recordService.saveScore(new RecordInput(run.id(), samples.get(1).id(), second,
                List.of(), null, null, 120L, 400, List.of()));
    }

    /** Opens a run, starts it and scores both samples so it reaches its terminal state. */
    RunView finishedRun(RubricView rubric, EvalSetVersionView set, String targetRef,
                        int first, int second) {
        RunView run = openRun(rubric, set, targetRef);
        runService.start(run.id());
        scoreAll(run, first, second);
        return run;
    }
}
