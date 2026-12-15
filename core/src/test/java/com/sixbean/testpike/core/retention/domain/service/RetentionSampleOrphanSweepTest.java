package com.sixbean.testpike.core.retention.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.FixtureInserts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the R93-guarded orphan sweep folded into the training-sample retention row:
 * a reject snapshot whose case row was physically removed outside the
 * CasePurgeSupport cascade (raw-SQL cleanup channels) must not linger forever,
 * while live-case rows, other sample types and the case_id=0 sentinel stay.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RetentionSampleOrphanSweepTest {

    @Autowired
    private RetentionService retentionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> seededSampleIds = new ArrayList<>();
    private final List<Long> seededCaseIds = new ArrayList<>();

    @AfterEach
    void removeSeedRows() {
        for (Long id : seededSampleIds) {
            jdbcTemplate.update("DELETE FROM tp_training_sample WHERE id = ?", id);
        }
        for (Long id : seededCaseIds) {
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", id);
        }
        seededSampleIds.clear();
        seededCaseIds.clear();
    }

    private Long anyProjectId() {
        return jdbcTemplate.queryForObject("SELECT id FROM tp_project ORDER BY id LIMIT 1", Long.class);
    }

    private long seedCase(long projectId) {
        long uniq = System.nanoTime() % 1_000_000_000L;
        long id = FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_test_case (case_no, project_id, title, priority, confidence,"
                        + " end_type, status, source, steps_text, deleted, created_by)"
                        + " VALUES (?, ?, ?, 1, 2, 'web', 1, 1, 'orphan-sweep seed', 0, 1)",
                "ORSW-" + uniq, projectId, "orphan-sweep case " + uniq);
        seededCaseIds.add(id);
        return id;
    }

    private long seedSample(long caseId, String sampleType) {
        return FixtureInserts.insertReturningId(jdbcTemplate,
                "INSERT INTO tp_training_sample (case_id, sample_type, sample_json, source_version,"
                        + " created_at) VALUES (?, ?, '{}'::jsonb, 1, ?)",
                caseId, sampleType, LocalDateTime.now());
    }

    private long countById(long id) {
        Long c = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_training_sample WHERE id = ?", Long.class, id);
        return c == null ? 0 : c;
    }

    @Test
    void orphanRejectSnapshotsArePurgedWhileGuardedRowsStay() {
        long projectId = anyProjectId();
        long liveCaseId = seedCase(projectId);
        long deadCaseId = seedCase(projectId);
        seededCaseIds.remove(Long.valueOf(deadCaseId));
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", deadCaseId);

        long liveRejectId = seedSample(liveCaseId, "驳回"); // no-cjk-keep: business sample_type value of the review-reject flow
        long orphanRejectId = seedSample(deadCaseId, "驳回"); // no-cjk-keep: business sample_type value of the review-reject flow
        long orphanDiffId = seedSample(deadCaseId, "修改差异"); // no-cjk-keep: business sample_type value written alongside reject rows
        long sentinelRejectId = seedSample(0L, "驳回"); // no-cjk-keep: business sample_type value; case_id=0 is the no-owner sentinel
        seededSampleIds.addAll(List.of(liveRejectId, orphanRejectId, orphanDiffId, sentinelRejectId));

        retentionService.run();

        assertEquals(1L, countById(liveRejectId), "live-case reject sample must stay (red line)");
        assertEquals(0L, countById(orphanRejectId), "orphan reject snapshot must be swept");
        assertEquals(1L, countById(orphanDiffId), "other sample types are outside the guarded sweep");
        assertEquals(1L, countById(sentinelRejectId), "case_id=0 sentinel rows are outside the guarded sweep");
    }

    @Test
    void previewCountsOrphanRejectSnapshotsLikeTheRunDoes() {
        long projectId = anyProjectId();
        long deadCaseId = seedCase(projectId);
        seededCaseIds.remove(Long.valueOf(deadCaseId));
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", deadCaseId);
        long orphanRejectId = seedSample(deadCaseId, "驳回"); // no-cjk-keep: business sample_type value of the review-reject flow
        seededSampleIds.add(orphanRejectId);

        long sampleCount = retentionService.preview().stream()
                .filter(item -> "retention.training-sample-days".equals(item.configKey()))
                .mapToLong(item -> item.count())
                .findFirst()
                .orElse(-1L);

        org.junit.jupiter.api.Assertions.assertTrue(sampleCount >= 1,
                "preview must include the seeded orphan snapshot in its sample count, got " + sampleCount);
    }
}
