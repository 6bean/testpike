package com.sixbean.testpike.admin.requirement.infrastructure.remote.client;

import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.requirement.api.dto.CaseBriefView;
import com.sixbean.testpike.admin.requirement.api.dto.CreateRequirementRequest;
import com.sixbean.testpike.admin.requirement.api.dto.LinkResultView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementAnchorSweepView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementBatchDeleteView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementReanchorEventsView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementReanchorRunView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementReanchorView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementVersionView;
import com.sixbean.testpike.admin.requirement.api.dto.TraceChainView;
import com.sixbean.testpike.admin.requirement.api.dto.UpdateRequirementRequest;

import java.util.ArrayList;
import java.util.List;


public class StubCoreRequirementClient implements CoreRequirementClient {

    private final List<RequirementView> requirementsByCase = new ArrayList<>();

    /** Source-anchored id answers the hand-off tests drive; default empty. */
    private final List<Long> sourceIds = new ArrayList<>();

    public void withRequirementIdsForSource(Long... ids) {
        sourceIds.clear();
        sourceIds.addAll(List.of(ids));
    }

    @Override
    public List<Long> requirementIdsBySource(long projectId, String sourceId) {
        return List.copyOf(sourceIds);
    }

 
    private volatile List<Long> offlineHitIds = List.of();

    
    private volatile long[] lastUnlink;

    public void withLinkedRequirements(RequirementView... requirements) {
        requirementsByCase.clear();
        List.of(requirements).forEach(requirementsByCase::add);
    }

    public void withOfflineCaseIds(Long... caseIds) {
        this.offlineHitIds = List.of(caseIds);
    }

    public long[] lastUnlink() {
        return lastUnlink;
    }

    private final List<RequirementView> requirements = new ArrayList<>();

    private volatile RequirementReanchorView reanchorOutcome;

    private volatile RequirementReanchorRunView startRunOutcome;

    private volatile long[] lastStartRun;

    private volatile RequirementAnchorSweepView sweepOutcome;

    private volatile long[] lastReanchor;

    private volatile long[] lastSweep;

    private volatile RequirementBatchDeleteView batchDeleteOutcome;

    private volatile long[] lastBatchDelete;

    private volatile List<Long> lastBatchDeleteIds = List.of();

    public void withRequirements(RequirementView... views) {
        requirements.clear();
        List.of(views).forEach(requirements::add);
    }

    public void withReanchorOutcome(RequirementReanchorView outcome) {
        this.reanchorOutcome = outcome;
    }

    public void withSweepOutcome(RequirementAnchorSweepView outcome) {
        this.sweepOutcome = outcome;
    }

    public void withStartRunOutcome(RequirementReanchorRunView outcome) {
        this.startRunOutcome = outcome;
    }

    /** [projectId, targetDocumentId] of the last launched batch run (-1 = null target). */
    public long[] lastStartRun() {
        return lastStartRun;
    }

    /** [requirementId, targetDocumentId] of the last single relink (-1 = null target). */
    public long[] lastReanchor() {
        return lastReanchor;
    }

    /** [projectId, targetDocumentId] of the last batch relink (-1 = null target). */
    public long[] lastSweep() {
        return lastSweep;
    }

    public void withBatchDeleteOutcome(RequirementBatchDeleteView outcome) {
        this.batchDeleteOutcome = outcome;
    }

    /** [projectId] of the last batch delete (-1 = never called). */
    public long[] lastBatchDelete() {
        return lastBatchDelete;
    }

    public List<Long> lastBatchDeleteIds() {
        return lastBatchDeleteIds;
    }

    private static long target(Long targetDocumentId) {
        return targetDocumentId == null ? -1L : targetDocumentId;
    }

    
    public static RequirementView reqView(long id, long projectId, int status) {
        return new RequirementView(id, projectId, 3, "R-" + id, "requirement-" + id, null,
                status, "3.1", 1L, null, null, 1, null, null, null);
    }

    @Override
    public PageView<RequirementView> listRequirements(long projectId, Integer status, String keyword,
                                                      int page, int size, String sortBy, String sortDir,
                                                      String ids, String fingerprint) {
        throw new UnsupportedOperationException("requirement list queries are not exercised by this unit test");
    }

    @Override
    public PageView<RequirementView> listUncoveredRequirements(long projectId, int page, int size) {
        throw new UnsupportedOperationException("requirement-without-cases queries are not exercised by this unit test");
    }

    @Override
    public RequirementView getRequirement(long requirementId) {
        return requirements.stream().filter(r -> r.id() == requirementId).findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "stub has no requirement " + requirementId + " (seed it with withRequirements)"));
    }

    @Override
    public RequirementView createRequirement(long projectId, CreateRequirementRequest request) {
        throw new UnsupportedOperationException("requirement creation are not exercised by this unit test");
    }

    @Override
    public RequirementView updateRequirement(long requirementId, UpdateRequirementRequest request) {
        throw new UnsupportedOperationException("requirement updates are not exercised by this unit test");
    }

    @Override
    public long deleteRequirement(long requirementId) {
        throw new UnsupportedOperationException("requirement deletion are not exercised by this unit test");
    }

    @Override
    public LinkResultView linkCases(long requirementId, List<Long> caseIds) {
        throw new UnsupportedOperationException("requirement-side linking are not exercised by this unit test");
    }

    @Override
    public long unlinkCase(long requirementId, long caseId) {
        this.lastUnlink = new long[] {requirementId, caseId};
        return requirementId;
    }

    @Override
    public List<RequirementView> listRequirementsByCaseId(long caseId) {
        return List.copyOf(requirementsByCase);
    }

    @Override
    public List<CaseBriefView> listCasesByRequirementId(long requirementId) {
        throw new UnsupportedOperationException("linked case queries are not exercised by this unit test");
    }

    @Override
    public List<RequirementVersionView> listRequirementVersions(long requirementId) {
        throw new UnsupportedOperationException("unit tests do not exercise the requirement version chain read");
    }

    @Override
    public List<Long> offlineCaseIds(long projectId, List<Long> caseIds) {
        return caseIds.stream().filter(offlineHitIds::contains).toList();
    }

    @Override
    public TraceChainView traceChainOfRequirement(long requirementId) {
        throw new UnsupportedOperationException("traceability chain queries are not exercised by this unit test");
    }

    @Override
    public TraceChainView traceChainOfCase(long caseId) {
        throw new UnsupportedOperationException("traceability chain queries are not exercised by this unit test");
    }

    @Override
    public RequirementReanchorView reanchorRequirement(long requirementId, Long targetDocumentId) {
        lastReanchor = new long[]{requirementId, target(targetDocumentId)};
        if (reanchorOutcome != null) {
            return reanchorOutcome;
        }
        return new RequirementReanchorView(requirementId, targetDocumentId, "REANCHORED",
                "exact", List.of(1L), null, "relinked");
    }

    @Override
    public RequirementAnchorSweepView reanchorProjectRequirements(long projectId, Long targetDocumentId) {
        lastSweep = new long[]{projectId, target(targetDocumentId)};
        if (sweepOutcome != null) {
            return sweepOutcome;
        }
        return new RequirementAnchorSweepView(0, 0, 0, 0, List.of());
    }

    @Override
    public RequirementReanchorRunView startProjectReanchorRun(long projectId, Long targetDocumentId) {
        lastStartRun = new long[]{projectId, target(targetDocumentId)};
        if (startRunOutcome != null) {
            return startRunOutcome;
        }
        return new RequirementReanchorRunView("stub-run", 0);
    }

    @Override
    public RequirementReanchorEventsView reanchorRunEvents(String runId, long cursor, Integer limit) {
        return new RequirementReanchorEventsView(runId, null, cursor, true, List.of());
    }

    @Override
    public RequirementBatchDeleteView batchDeleteRequirements(long projectId, List<Long> ids, String remark) {
        lastBatchDelete = new long[]{projectId};
        lastBatchDeleteIds = List.copyOf(ids);
        if (batchDeleteOutcome != null) {
            return batchDeleteOutcome;
        }
        return new RequirementBatchDeleteView(List.copyOf(ids), List.of());
    }
}
