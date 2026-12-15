package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.FixtureInserts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Contract pin for the single-source purge cascade: tp_training_sample carries no
 * FK into tp_test_case, so only the CasePurgeSupport child-table list protects it.
 * Both purge shapes (by case ids, by project) must drop the reject snapshots of the
 * targeted cases while every other case's sample stays untouched (red line).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CasePurgeSampleCascadeTest {

    @Autowired
    private CasePurgeSupport casePurgeSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> seededSampleIds = new ArrayList<>();
    private final List<Long> seededCaseIds = new ArrayList<>();
    private final List<Long> seededProjectIds = new ArrayList<>();

    @AfterEach
    void removeSeedRows() {
        for (Long id : seededSampleIds) {
            jdbcTemplate.update("DELETE FROM tp_training_sample WHERE id = ?", id);
        }
        for (Long id : seededCaseIds) {
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", id);
        }
        for (Long id : seededProjectIds) {
            jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", id);
        }
        seededSampleIds.clear();
        seededCaseIds.clear();
        seededProjectIds.clear();
    }

    private long seedProject(String name) {
        long uniq = System.nanoTime() % 1_000_000_000L;
        long id = FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                name + "-" + uniq, "CPS" + uniq);
        seededProjectIds.add(id);
        return id;
    }

    private long seedCase(long projectId, String tag) {
        long uniq = System.nanoTime() % 1_000_000_000L;
        long id = FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_test_case (case_no, project_id, title, priority, confidence,"
                        + " end_type, status, source, steps_text, deleted, created_by)"
                        + " VALUES (?, ?, ?, 1, 2, 'web', 1, 1, 'purge-cascade seed', 0, 1)",
                "CPSC-" + tag + "-" + uniq, projectId, "purge cascade " + tag + " " + uniq);
        seededCaseIds.add(id);
        return id;
    }

    private long seedSample(long caseId) {
        long id = FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_training_sample (case_id, sample_type, sample_json, source_version)"
                        + " VALUES (?, '驳回', '{}'::jsonb, 1)", caseId); // no-cjk-keep: business sample_type value of the review-reject flow
        seededSampleIds.add(id);
        return id;
    }

    private long countById(long id) {
        Long c = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_training_sample WHERE id = ?", Long.class, id);
        return c == null ? 0 : c;
    }

    @Test
    void purgeByCaseIdsDropsRejectSnapshotsOfTargetedCasesOnly() {
        long projectId = seedProject("purge-cascade-a");
        long doomedCase = seedCase(projectId, "doomed");
        long stayCase = seedCase(projectId, "stay");
        long doomedSample = seedSample(doomedCase);
        long staySample = seedSample(stayCase);

        casePurgeSupport.cleanByCaseIds(List.of(doomedCase));

        assertEquals(0L, countById(doomedSample), "sample of the purged case must cascade away");
        assertEquals(1L, countById(staySample), "sample of an untouched case must stay");
    }

    @Test
    void purgeByProjectDropsSamplesOfItsCasesAndSparesOtherProjects() {
        long doomedProject = seedProject("purge-cascade-b");
        long stayProject = seedProject("purge-cascade-c");
        long doomedCase = seedCase(doomedProject, "doomed");
        long stayCase = seedCase(stayProject, "stay");
        long doomedSample = seedSample(doomedCase);
        long staySample = seedSample(stayCase);

        casePurgeSupport.cleanByProject(doomedProject);

        assertEquals(0L, countById(doomedSample), "project purge must cascade its reject snapshots");
        assertEquals(1L, countById(staySample), "another project's sample must stay");
    }
}
