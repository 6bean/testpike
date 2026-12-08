package com.sixbean.testpike.admin.cases.infrastructure.remote.client;

import com.sixbean.testpike.admin.batch.api.dto.BatchStartResultView;
import com.sixbean.testpike.admin.cases.api.dto.AssignBatchResultView;
import com.sixbean.testpike.admin.cases.api.dto.AssignResultView;
import com.sixbean.testpike.admin.cases.api.dto.AutoAssignResultView;
import com.sixbean.testpike.admin.cases.api.dto.BatchEditResultView;
import com.sixbean.testpike.admin.cases.api.dto.BatchReviewResultView;
import com.sixbean.testpike.admin.cases.api.dto.CaseExportResultView;
import com.sixbean.testpike.admin.cases.api.dto.CaseReviewLogView;
import com.sixbean.testpike.admin.cases.api.dto.CaseRecycleView;
import com.sixbean.testpike.admin.cases.api.dto.CaseRollbackResultView;
import com.sixbean.testpike.admin.cases.api.dto.CaseVersionDiffView;
import com.sixbean.testpike.admin.cases.api.dto.CaseVersionView;
import com.sixbean.testpike.admin.cases.api.dto.CaseView;
import com.sixbean.testpike.admin.cases.api.dto.CreateCaseRequest;
import com.sixbean.testpike.admin.cases.api.dto.ExportCasesRequest;
import com.sixbean.testpike.admin.cases.api.dto.ReviewCaseRequest;
import com.sixbean.testpike.admin.cases.api.dto.ReviewResultView;
import com.sixbean.testpike.admin.cases.api.dto.UpdateCaseRequest;
import com.sixbean.testpike.admin.project.api.dto.PageView;

import java.util.List;


public class StubCoreCaseClient implements CoreCaseClient {

    private volatile CaseView caseView;

    @Override
    public List<com.sixbean.testpike.admin.cases.api.dto.FlakyRestoreProposalView>
            flakyRestoreProposals(long projectId) {
        throw new UnsupportedOperationException("flaky recovery proposal queries are not exercised by this unit test");
    }

    public void withCase(long caseId, long projectId) {
        this.caseView = new CaseView(caseId, "guard-case-" + caseId, projectId, "guard case title", null, null,
                1, 1, "web", 1, null, 1, null, null, 3, null, 1L, null, null, null, null, 0, null, null,
                null, 0, null, null, null, null);
    }

    @Override
    public PageView<CaseView> listCases(long projectId, Integer status, String keyword, Integer priority,
                                        Integer confidence, Long assigneeId, Integer phase, List<Long> tagIds,
                                        String sortBy, String sortDir, int page, int size,
                                        Boolean excellentOnly, long programId,
                                        String sourceFacet, Integer evidenceGrade,
                                        String automationTarget, Boolean overdue) {
        throw new UnsupportedOperationException("case list queries are not exercised by this unit test");
    }

    @Override
    public CaseView getCase(long caseId) {
        CaseView view = caseView;
        if (view == null || view.id() != caseId) {
            throw new com.sixbean.testpike.common.exception.ServiceException(
                    "case not found or already deleted", com.sixbean.testpike.common.exception.BizErrorCode.NOT_FOUND);
        }
        return view;
    }

    @Override
    public CaseView createCase(CreateCaseRequest request) {
        throw new UnsupportedOperationException("case creation are not exercised by this unit test");
    }

    @Override
    public CaseView updateCase(long caseId, UpdateCaseRequest request) {
        throw new UnsupportedOperationException("case updates are not exercised by this unit test");
    }

    @Override
    public ReviewResultView reviewCase(long caseId, ReviewCaseRequest request) {
        throw new UnsupportedOperationException("reviews are not exercised by this unit test");
    }

    @Override
    public com.sixbean.testpike.admin.cases.api.dto.ReviewLockView acquireReviewLock(long caseId) {
        throw new UnsupportedOperationException("review locks are not exercised by this unit test (lock semantics covered by core L2 and L3)");
    }

    @Override
    public com.sixbean.testpike.admin.cases.api.dto.ReviewLockView heartbeatReviewLock(long caseId) {
        throw new UnsupportedOperationException("review lock heartbeats are not exercised by this unit test");
    }

    @Override
    public void releaseReviewLock(long caseId) {
        throw new UnsupportedOperationException("review lock releases are not exercised by this unit test");
    }

    @Override
    public BatchReviewResultView batchReviewCases(long projectId, String action, String remark,
                                                  List<Long> caseIds, Boolean confirmLowConfidence,
                                                  List<String> feedbackTypes) {
        throw new UnsupportedOperationException("batch reviews are not exercised by this unit test");
    }

    @Override
    public AssignResultView assignCase(long caseId, Long assigneeId) {
        throw new UnsupportedOperationException("assignment are not exercised by this unit test");
    }

    @Override
    public AssignBatchResultView batchAssignCases(long projectId, List<Long> caseIds, Long assigneeId) {
        throw new UnsupportedOperationException("batch assignment are not exercised by this unit test");
    }

    @Override
    public AutoAssignResultView autoAssign(long projectId, List<Long> caseIds, boolean preview) {
        throw new UnsupportedOperationException("automatic assignment are not exercised by this unit test");
    }

    @Override
    public BatchEditResultView batchEditCases(long projectId, List<Long> caseIds,
                                              Integer phase, Integer priority, List<Long> tagIds) {
        throw new UnsupportedOperationException("batch edits are not exercised by this unit test");
    }

    @Override
    public long deleteCase(long caseId) {
        throw new UnsupportedOperationException("case deletion are not exercised by this unit test");
    }

    @Override
    public long deleteCaseInBatch(long caseId, int batchSize) {
        throw new UnsupportedOperationException("batch case deletion is not exercised by this unit test");
    }

    @Override
    public BatchStartResultView quickExecute(long caseId, Long envId, String browser) {
        throw new UnsupportedOperationException("quick execution are not exercised by this unit test");
    }

    @Override
    public CaseView cloneCase(long caseId, Long targetProjectId) {
        throw new UnsupportedOperationException("case cloning are not exercised by this unit test");
    }

    @Override
    public List<CaseReviewLogView> listReviewLogs(long caseId) {
        throw new UnsupportedOperationException("review history queries are not exercised by this unit test");
    }

    @Override
    public List<CaseVersionView> listVersions(long caseId) {
        throw new UnsupportedOperationException("version queries are not exercised by this unit test");
    }

    @Override
    public CaseVersionDiffView diffVersion(long caseId, int version, Integer baseVersion) {
        throw new UnsupportedOperationException("version diffs are not exercised by this unit test");
    }

    @Override
    public CaseRollbackResultView rollback(long caseId, int targetVersion, Integer version) {
        throw new UnsupportedOperationException("rollback are not exercised by this unit test");
    }

    @Override
    public CaseView setFlaky(long caseId, boolean isolated, String reason) {
        throw new UnsupportedOperationException("flaky marking is not exercised by this unit test");
    }

    @Override
    public CaseView setExcellent(long caseId, boolean excellent, int version) {
        throw new UnsupportedOperationException("excellent marking are not exercised by this unit test");
    }

    @Override
    public List<String> checkReferences(long caseId) {
        throw new UnsupportedOperationException("reference checks are not exercised by this unit test");
    }

    @Override
    public PageView<CaseRecycleView> listRecycleBin(long projectId, String keyword, int page, int size) {
        throw new UnsupportedOperationException("recycle bin queries are not exercised by this unit test");
    }

    @Override
    public CaseRecycleView recycleEntry(long caseId) {
        throw new UnsupportedOperationException("recycle bin row queries are not exercised by this unit test");
    }

    @Override
    public CaseView restoreCase(long caseId, int version) {
        throw new UnsupportedOperationException("restore are not exercised by this unit test");
    }

    @Override
    public long purgeCase(long caseId) {
        throw new UnsupportedOperationException("permanent deletion are not exercised by this unit test");
    }

    @Override
    public long clearRecycleBin(long projectId) {
        throw new UnsupportedOperationException("purging the recycle bin are not exercised by this unit test");
    }

    @Override
    public CaseExportResultView exportCases(ExportCasesRequest request) {
        throw new UnsupportedOperationException("export are not exercised by this unit test");
    }
}
