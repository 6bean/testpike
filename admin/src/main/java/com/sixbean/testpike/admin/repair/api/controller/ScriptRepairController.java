package com.sixbean.testpike.admin.repair.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.app.component.CaseProjectResolver;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.repair.api.dto.RepairAnswerRequest;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairEventView;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairView;
import com.sixbean.testpike.admin.repair.infrastructure.remote.client.ScriptRepairClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequestMapping("/api/v1/script-repairs")
public class ScriptRepairController {

    private final ScriptRepairClient scriptRepairClient;
    private final ProjectAccessGuard guard;
    private final CaseProjectResolver caseProjectResolver;

    public ScriptRepairController(ScriptRepairClient scriptRepairClient,
                                  ProjectAccessGuard guard,
                                  CaseProjectResolver caseProjectResolver) {
        this.scriptRepairClient = scriptRepairClient;
        this.guard = guard;
        this.caseProjectResolver = caseProjectResolver;
    }

    
    @GetMapping
    public Response<PageView<ScriptRepairView>> list(@RequestParam(required = false) Long projectId,
                                                     @RequestParam(required = false) Long caseId,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        CurrentUser user = UserContext.current();
        Long effectiveProjectId = projectId;
        if (effectiveProjectId == null && caseId != null) {
            effectiveProjectId = caseProjectResolver.resolveProjectId(caseId);
        }
        if (effectiveProjectId == null) {
            if (!guard.isSystemManager(user)) {
                throw new ServiceException(
                        "Viewing cross-project repair records needs system administrator rights. For"
                            + " records inside one project, pick that project in the header and open"
                            + " AI Repair Records, or enter through the repair panel on the case detail page.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.repairCrossProject");
            }
        } else {
            guard.assertCanView(user, effectiveProjectId);
        }
        return Response.builderSuccess(
                scriptRepairClient.list(effectiveProjectId, caseId, page, size));
    }

    /**
     * Operator answer to a repair question card. The operator is the logged-in
     * user (never the body); the case's project decides the write permission.
     */
    @PostMapping("/answer")
    public Response<Boolean> answer(@RequestBody RepairAnswerRequest request) {
        CurrentUser user = UserContext.current();
        if (request.caseId() == null) {
            throw new ServiceException("The case is missing: start a script repair from the repair"
                    + " panel on the case detail page, then answer the question card that the"
                    + " repair exits with.",
                    BizErrorCode.VALIDATION_ERROR);
        }
        Long projectId = caseProjectResolver.resolveProjectId(request.caseId());
        guard.assertCanWriteCase(user, projectId);
        return Response.builderSuccess(
                scriptRepairClient.answer(request.caseId(), request.answer()));
    }

    /**
     * Question-card window of one case's repair face: the case detail page's
     * repair panel tails it to show the question the repair loop parked on.
     * Read-only; the case's project decides the view permission, and a case
     * without a project answers a named refusal instead of an empty pane.
     */
    @GetMapping("/cases/{caseId}/process-events")
    public Response<List<ScriptRepairEventView>> processEvents(@PathVariable long caseId,
                                                               @RequestParam(defaultValue = "0") long cursor,
                                                               @RequestParam(required = false) Integer limit) {
        CurrentUser user = UserContext.current();
        Long projectId = caseProjectResolver.resolveProjectId(caseId);
        if (projectId == null) {
            throw new ServiceException("Case " + caseId + " was not found: start from the case detail page's"
                    + " repair panel and answer the question card listed there.",
                    BizErrorCode.NOT_FOUND);
        }
        guard.assertCanView(user, projectId);
        return Response.builderSuccess(scriptRepairClient.processEvents(caseId, cursor, limit));
    }
}
