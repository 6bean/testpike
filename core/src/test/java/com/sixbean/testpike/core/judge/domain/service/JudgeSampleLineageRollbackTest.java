package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.GenerationBatchView;
import com.sixbean.testpike.core.judge.api.dto.SampleInput;
import com.sixbean.testpike.core.judge.api.dto.SampleView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lineage write-through and exact-batch rollback for variant-expanded
 * evaluation samples: published rows persist their generation batch id,
 * the ledger exposes which batches produced how many rows, and one rollback
 * call removes exactly the rows of one batch — hand-authored siblings stay
 * untouched and a replayed rollback is an idempotent zero-write no-op (R28).
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeSampleLineageRollbackTest {

    private static final String FIXTURE_LIKE = "t780lr.%";
    private static final String BATCH_A = "vb-ut-alpha";
    private static final String BATCH_B = "vb-ut-beta";

    @Autowired
    private JudgeSampleService judgeSampleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE ?", FIXTURE_LIKE);
    }

    @Test
    void publishPersistsLineageAndHandAuthoredRowsStayNullBatched() {
        judgeSampleService.publish("t780lr.basic", List.of(
                new SampleInput("variant q1", "a1", List.of(), "ai-generated", 0, BATCH_A),
                new SampleInput("variant q2", "a2", List.of(), "ai-generated", 0, BATCH_A),
                new SampleInput("hand q", "a3", List.of(), "manual", 0)), 9101L);

        List<SampleView> rows = judgeSampleService.listSamples("t780lr.basic", 1);
        assertEquals(3, rows.size());
        assertEquals(BATCH_A, rows.get(0).genBatch());
        assertEquals(BATCH_A, rows.get(1).genBatch());
        assertNull(rows.get(2).genBatch(), "legacy five-arg input writes a null lineage");
    }

    @Test
    void batchLedgerCountsOnlyRowCarryingALineage() {
        judgeSampleService.publish("t780lr.ledger", List.of(
                new SampleInput("v1", null, List.of(), "ai-generated", 0, BATCH_A),
                new SampleInput("v2", null, List.of(), "ai-generated", 0, BATCH_B),
                new SampleInput("h", null, List.of(), "manual", 0)), 9101L);

        List<GenerationBatchView> ledger = judgeSampleService.listGenerationBatches();
        GenerationBatchView a = ledger.stream()
                .filter(row -> BATCH_A.equals(row.genBatch())).findFirst().orElseThrow();
        assertEquals("t780lr.ledger", a.setName());
        assertEquals(1, a.sampleCount());
        assertTrue(ledger.stream().noneMatch(row -> row.genBatch() == null),
                "rows without lineage never pollute the batch ledger");
    }

    @Test
    void rollbackRemovesExactlyOneBatchAndIsIdempotent() {
        EvalSetVersionView pub = judgeSampleService.publish("t780lr.rollback", List.of(
                new SampleInput("v1", null, List.of(), "ai-generated", 0, BATCH_A),
                new SampleInput("v2", null, List.of(), "ai-generated", 0, BATCH_A),
                new SampleInput("h", null, List.of(), "manual", 0)), 9101L);

        assertEquals(2, judgeSampleService.removeGenerationBatch(BATCH_A));
        List<SampleView> left = judgeSampleService.listSamples("t780lr.rollback", pub.version());
        assertEquals(1, left.size());
        assertEquals("h", left.get(0).input());

        assertEquals(0, judgeSampleService.removeGenerationBatch(BATCH_A),
                "replayed rollback writes nothing (idempotent face)");
    }

    @Test
    void blankBatchIdIsRefusedNamingTheInputAndTheEntry() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> judgeSampleService.removeGenerationBatch("  "));
        assertTrue(refusal.getMessage().contains("t780lr.rollback")
                        || refusal.getMessage().toUpperCase().contains("BATCH"),
                "refusal must point at the missing batch identifier value");
    }
}
