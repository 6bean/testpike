package com.sixbean.testpike.core.requirement.api.controller;

import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.requirement.api.dto.CaseOfflineReqCheckInput;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteInput;
import com.sixbean.testpike.core.requirement.api.dto.RequirementBatchDeleteResult;
import com.sixbean.testpike.core.requirement.api.dto.RequirementCreateInput;
import com.sixbean.testpike.core.requirement.api.dto.RequirementInfo;
import com.sixbean.testpike.core.requirement.api.dto.RequirementVersionInfo;
import com.sixbean.testpike.core.requirement.api.dto.RequirementLinkInput;
import com.sixbean.testpike.core.requirement.api.dto.RequirementLinkResult;
import com.sixbean.testpike.core.requirement.api.dto.RequirementQuery;
import com.sixbean.testpike.core.requirement.api.dto.RequirementUpdateInput;
import com.sixbean.testpike.core.requirement.domain.component.RequirementBatchDeletion;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService;
import com.sixbean.testpike.core.requirement.domain.service.RequirementService;


import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
public class RequirementInternalController {

    private final RequirementService requirementService;
    private final RequirementAnchorService requirementAnchorService;
    private final RequirementBatchDeletion requirementBatchDeletion;

    public RequirementInternalController(RequirementService requirementService,
                                         RequirementAnchorService requirementAnchorService,
                                         RequirementBatchDeletion requirementBatchDeletion) {
        this.requirementService = requirementService;
        this.requirementAnchorService = requirementAnchorService;
        this.requirementBatchDeletion = requirementBatchDeletion;
    }

    /** Requirement list (status/keyword/paging/whitelisted sort; projectId required, H1 scope).
 * Optional ids = comma-separated allow-list for the structured deep-link handoff. */
    @GetMapping("/internal/requirements/ids")
    public Response<java.util.List<Long>> idsBySource(@RequestParam long projectId,
                                                      @RequestParam String sourceId) {
        return Response.builderSuccess(requirementService.listIdsBySource(projectId, sourceId));
    }

    @GetMapping("/internal/requirements")
    public Response<PageResult<RequirementInfo>> list(@RequestParam long projectId,
                                                      @RequestParam(required = false) Integer status,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "10") int size,
                                                      @RequestParam(required = false) String sortBy,
                                                      @RequestParam(required = false) String sortDir,
                                                      @RequestParam(required = false) String ids,
                                                      @RequestParam(required = false) String fingerprint) {
        return Response.builderSuccess(requirementService.list(
                new RequirementQuery(projectId, status, keyword, page, size, sortBy, sortDir,
                        parseIdList(ids), fingerprint)));
    }

    /** Comma-separated id list → Long list; blank = no filter. A malformed token is a
     *  validation error (fail-closed), never a silently dropped id. */
    private static java.util.List<Long> parseIdList(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        java.util.List<Long> parsed = new java.util.ArrayList<>();
        for (String token : raw.split(",")) {
            if (token.isBlank()) {
                continue;
            }
            try {
                parsed.add(Long.parseLong(token.trim()));
            } catch (NumberFormatException e) {
                throw new com.sixbean.testpike.common.exception.ServiceException(
                        "需求点 ID 清单格式不合法（须为逗号分隔的数字）",
                        com.sixbean.testpike.common.exception.BizErrorCode.VALIDATION_ERROR);
            }
        }
        return parsed;
    }

    /** Case-gap page: this project's requirements with no covering live case
     *  (generation-entry chips; core refuses with a settings pointer while
     *  ai.doc.case-gap-suggest is off). */
    @GetMapping("/internal/requirements/uncovered")
    public Response<PageResult<RequirementInfo>> listUncovered(@RequestParam long projectId,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "10") int size) {
        return Response.builderSuccess(requirementService.listUncovered(projectId, page, size));
    }

    
    @GetMapping("/internal/requirements/{id}")
    public Response<RequirementInfo> get(@PathVariable long id) {
        return Response.builderSuccess(requirementService.get(id));
    }

    /** Requirement version chain, newest first (ledger page version dialog read surface). */
    @GetMapping("/internal/requirements/{id}/versions")
    public Response<List<RequirementVersionInfo>> listVersions(@PathVariable long id) {
        return Response.builderSuccess(requirementService.listVersions(id));
    }

 
    @PostMapping("/internal/requirements")
    public Response<RequirementInfo> create(@RequestBody RequirementCreateInput input) {
        return Response.builderSuccess(requirementService.create(OperatorContext.currentOperatorId(), input));
    }

    
    @PutMapping("/internal/requirements/{id}")
    public Response<RequirementInfo> update(@PathVariable long id, @RequestBody RequirementUpdateInput input) {
        return Response.builderSuccess(requirementService.update(OperatorContext.currentOperatorId(), id, input));
    }

    
    @DeleteMapping("/internal/requirements/{id}")
    public Response<Long> delete(@PathVariable long id) {
        return Response.builderSuccess(requirementService.delete(OperatorContext.currentOperatorId(), id));
    }

    /** Batch soft delete for requirement points of one project. Items commit on
     * their own: a refused row is reported, the rows already deleted stay
     * deleted, and the selection ceiling is enforced before the first write. */
    @PostMapping("/internal/requirements/batch-delete")
    public Response<RequirementBatchDeleteResult> batchDelete(@RequestBody RequirementBatchDeleteInput request) {
        return Response.builderSuccess(requirementBatchDeletion.delete(
                OperatorContext.currentOperatorId(), request.projectId(), request.ids(), request.remark()));
    }

    
    @PostMapping("/internal/requirements/{id}/cases")
    public Response<RequirementLinkResult> linkCases(@PathVariable long id, @RequestBody RequirementLinkInput input) {
        return Response.builderSuccess(requirementService.linkCases(
                OperatorContext.currentOperatorId(), id, input.caseIds()));
    }

    
    @DeleteMapping("/internal/requirements/{id}/cases/{caseId}")
    public Response<Long> unlinkCase(@PathVariable long id, @PathVariable long caseId) {
        return Response.builderSuccess(requirementService.unlinkCase(
                OperatorContext.currentOperatorId(), id, caseId));
    }

    
    @GetMapping("/internal/cases/{caseId}/requirements")
    public Response<List<RequirementInfo>> listByCaseId(@PathVariable long caseId) {
        return Response.builderSuccess(requirementService.listByCaseId(caseId));
    }

    
    @GetMapping("/internal/requirements/{id}/cases")
    public Response<List<CaseInfo>> listCases(@PathVariable long id) {
        return Response.builderSuccess(requirementService.listCasesByRequirementId(id));
    }

    
    @PostMapping("/internal/requirements/cases/offline-check")
    public Response<List<Long>> offlineCaseIds(@RequestBody CaseOfflineReqCheckInput input) {
        return Response.builderSuccess(
                requirementService.offlineCaseIds(input.projectId(), input.caseIds()));
    }

    /** Reattaches one requirement's source anchor onto live chunks of the target
     *  document (or the best-matching document of the project when the target is
     *  omitted). Answers the operator-facing outcome of the attempt. */
    @PostMapping("/internal/requirements/{id}/reanchor")
    public Response<RequirementAnchorService.Outcome> reanchor(
            @PathVariable long id, @RequestParam(required = false) Long targetDocumentId) {
        return Response.builderSuccess(requirementAnchorService.reanchor(id, targetDocumentId));
    }

    /** Reattaches every open loss of one project in one pass; unresolved rows come
     *  back with their own reason so the page can list what still needs a human. */
    @PostMapping("/internal/requirements/reanchor-project")
    public Response<RequirementAnchorService.SweepResult> reanchorProject(
            @RequestParam long projectId, @RequestParam(required = false) Long targetDocumentId) {
        return Response.builderSuccess(requirementAnchorService.reanchorProject(projectId, targetDocumentId));
    }

    /** Launches the batch reattachment as a background run and answers its run id
     *  immediately; progress is read back through the shared tail window below. */
    @PostMapping("/internal/requirements/reanchor-runs")
    public Response<RequirementAnchorService.ReanchorRun> startReanchorRun(
            @RequestParam long projectId, @RequestParam(required = false) Long targetDocumentId) {
        return Response.builderSuccess(requirementAnchorService.startProjectReanchor(projectId, targetDocumentId));
    }

    /** One cursor window of a launched run (same ledger door as every tail face). */
    @GetMapping("/internal/requirements/reanchor-runs/{runId}/events")
    public Response<RequirementAnchorService.RunEvents> reanchorRunEvents(
            @PathVariable String runId,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(requirementAnchorService.runEvents(runId, cursor, limit));
    }
}
