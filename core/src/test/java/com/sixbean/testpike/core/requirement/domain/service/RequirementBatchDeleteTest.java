package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteFailure;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteResult;
import com.sixbean.testpike.core.requirement.domain.component.RequirementBatchDeletion;
import com.sixbean.testpike.core.support.RequirementDedupFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real-database contract for the requirement-point batch delete door: the
 * listed points move to the recycle bin one by one, a row that belongs to
 * another project is reported as failed and stays alive, a replay writes
 * nothing, and an empty or over-limit selection is refused before any write.
 *
 * Runs against the real dev database - no mocks; fixtures are plain inserts
 * and are removed by id, factory tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
class RequirementBatchDeleteTest {

    private final List<Long> createdRequirementIds = new ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationContext appContext;
    @Autowired
    private RequirementBatchDeletion batchDeletion;

    private RequirementDedupFixture fixture;
    private long projectA;
    private long projectB;
    private long operatorId;

    @BeforeEach
    void seedProjects() {
        fixture = RequirementDedupFixture.fromContext(appContext, "rbd", "需求点批量删除契约项目");
        projectA = fixture.projectA();
        projectB = fixture.projectB();
        operatorId = jdbcTemplate.queryForObject("SELECT min(id) FROM tp_user", Long.class);
    }

    @AfterEach
    void cleanupRows() {
        for (Long id : createdRequirementIds) {
            jdbcTemplate.update("DELETE FROM tp_requirement_version WHERE requirement_id = ?", id);
            jdbcTemplate.update("DELETE FROM tp_requirement_anchor_audit WHERE requirement_id = ?", id);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE id = ?", id);
        }
        createdRequirementIds.clear();
        fixture.cleanup();
    }

    /** Each listed point of the project moves to the recycle bin; a foreign row is reported, not deleted. */
    @Test
    void deletesListedPointsReportsAForeignRowAndKeepsItAlive() {
        long first = insertRequirement(projectA, "批量删除甲");
        long second = insertRequirement(projectA, "批量删除乙");
        long foreign = insertRequirement(projectB, "另一项目的需求点");

        RequirementBatchDeleteResult result = batchDeletion.delete(
                operatorId, projectA, List.of(first, second, foreign), null);

        assertEquals(List.of(first, second), result.succeeded(),
                "both points of the requested project must be soft-deleted");
        assertEquals(1, result.failed().size(), "the foreign row must be reported, not silently dropped");
        RequirementBatchDeleteFailure failure = result.failed().get(0);
        assertEquals(foreign, failure.id());
        assertEquals("requirement.batchDelete.notInProject", failure.messageKey());
        assertEquals(1, deletedFlag(first), "first point must land in the recycle bin");
        assertEquals(1, deletedFlag(second), "second point must land in the recycle bin");
        assertEquals(0, deletedFlag(foreign), "a row of another project must stay untouched");
    }

    /** A replay of an already applied batch changes no row; deleted rows are reported as missing. */
    @Test
    void replayOfTheSameBatchWritesNothing() {
        long first = insertRequirement(projectA, "幂等甲");
        long second = insertRequirement(projectA, "幂等乙");
        batchDeletion.delete(operatorId, projectA, List.of(first, second), null);
        int versionAfterFirstRun = version(first);

        RequirementBatchDeleteResult replay = batchDeletion.delete(
                operatorId, projectA, List.of(first, second), null);

        assertTrue(replay.succeeded().isEmpty(), "nothing may be deleted twice");
        assertEquals(2, replay.failed().size());
        assertEquals(versionAfterFirstRun, version(first), "the replay must not bump the version");
        assertEquals(1, deletedFlag(first));
    }

    /** Duplicate ids in one request collapse to a single delete. */
    @Test
    void duplicateIdsCollapseToOneDelete() {
        long only = insertRequirement(projectA, "重复编号");

        RequirementBatchDeleteResult result = batchDeletion.delete(
                operatorId, projectA, List.of(only, only), null);

        assertEquals(List.of(only), result.succeeded());
        assertTrue(result.failed().isEmpty());
        assertEquals(1, deletedFlag(only));
    }

    /** A selection above the hot limit is refused before any row changes. */
    @Test
    void refusesSelectionAboveTheHotLimitWithoutDeletingAnything() {
        fixture.pin(RequirementBatchDeletion.MAX_IDS_KEY, "2");
        long first = insertRequirement(projectA, "超限甲");
        long second = insertRequirement(projectA, "超限乙");
        long third = insertRequirement(projectA, "超限丙");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> batchDeletion.delete(operatorId, projectA, List.of(first, second, third), null));

        assertEquals("requirement.batchDelete.overLimit", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("2"), "the refusal must name the limit, actual=" + refusal.getMessage());
        assertEquals(0, deletedFlag(first));
        assertEquals(0, deletedFlag(second));
        assertEquals(0, deletedFlag(third));
    }

    /** An empty selection is refused with a pointer at the selection step. */
    @Test
    void refusesAnEmptySelection() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> batchDeletion.delete(operatorId, projectA, List.of(), null));

        assertEquals("requirement.batchDelete.none", refusal.getMessageKey());
    }

    private long insertRequirement(long projectId, String title) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_requirement (project_id, source, title, acceptance_criteria, status, "
                        + "created_by) VALUES (?, 1, ?, '给定前置条件', 1, ?) RETURNING id",
                Long.class, projectId, title, operatorId);
        createdRequirementIds.add(id);
        return id;
    }

    private int deletedFlag(long requirementId) {
        Integer flag = jdbcTemplate.queryForObject(
                "SELECT deleted FROM tp_requirement WHERE id = ?", Integer.class, requirementId);
        return flag == null ? -1 : flag;
    }

    private int version(long requirementId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT version FROM tp_requirement WHERE id = ?", Integer.class, requirementId);
        return value == null ? -1 : value;
    }
}
