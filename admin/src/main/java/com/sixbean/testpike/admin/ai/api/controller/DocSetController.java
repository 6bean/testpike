package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.DocSetInfoView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocSetClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * User-facing door of the document-set grouping facade (document bundles
 * inside one project). Permission posture mirrors the document doors:
 * reads pass the project-member view guard, writes pass the requirement-input
 * write guard, and every id-addressed mutation first reads the row so the
 * verdict runs against the project the row reports — a caller-declared
 * project id can never widen or shrink the allow-set. Shape/ownership
 * verdicts are not repeated here; they live in core's DocSetService alone.
 */
@RestController
@RequestMapping("/api/v1/ai/doc-sets")
public class DocSetController {

    private final CoreDocSetClient coreDocSetClient;
    private final ProjectAccessGuard guard;

    public DocSetController(CoreDocSetClient coreDocSetClient, ProjectAccessGuard guard) {
        this.coreDocSetClient = coreDocSetClient;
        this.guard = guard;
    }

    @GetMapping
    public Response<PageView<DocSetInfoView>> list(@RequestParam long projectId,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        CurrentUser user = UserContext.current();
        guard.assertCanView(user, projectId);
        return Response.builderSuccess(coreDocSetClient.list(projectId, page, size));
    }

    @PostMapping
    public Response<DocSetInfoView> create(@RequestParam long projectId,
                                           @RequestParam String name,
                                           @RequestParam(required = false) String note) {
        CurrentUser user = UserContext.current();
        guard.assertCanWriteRequirement(user, projectId);
        return Response.builderSuccess(coreDocSetClient.create(projectId, name, note));
    }

    @GetMapping("/{id}")
    public Response<DocSetInfoView> get(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocSetInfoView set = coreDocSetClient.get(id);
        guard.assertCanView(user, set.projectId());
        return Response.builderSuccess(set);
    }

    @PatchMapping("/{id}")
    public Response<DocSetInfoView> rename(@PathVariable long id,
                                           @RequestParam String name,
                                           @RequestParam(required = false) String note) {
        CurrentUser user = UserContext.current();
        DocSetInfoView set = coreDocSetClient.get(id);
        guard.assertCanWriteRequirement(user, set.projectId());
        return Response.builderSuccess(coreDocSetClient.rename(id, name, note));
    }

    @DeleteMapping("/{id}")
    public Response<Void> delete(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocSetInfoView set = coreDocSetClient.get(id);
        guard.assertCanWriteRequirement(user, set.projectId());
        coreDocSetClient.delete(id);
        return Response.builderSuccess(null);
    }

    /** One-click bundling of checked documents; core scopes and names any offender. */
    @PostMapping("/{id}/assign")
    public Response<Map<String, Integer>> assign(@PathVariable long id,
                                                 @RequestBody List<Long> documentIds) {
        CurrentUser user = UserContext.current();
        DocSetInfoView set = coreDocSetClient.get(id);
        guard.assertCanWriteRequirement(user, set.projectId());
        return Response.builderSuccess(coreDocSetClient.assign(id, documentIds));
    }

    /** Detach door, project-scoped: the guard verdict runs over the declared
     *  project and core refuses rows outside it, closing the cross-project hole. */
    @PostMapping("/unassign")
    public Response<Map<String, Integer>> unassign(@RequestParam long projectId,
                                                   @RequestBody List<Long> documentIds) {
        CurrentUser user = UserContext.current();
        guard.assertCanWriteRequirement(user, projectId);
        return Response.builderSuccess(coreDocSetClient.unassign(projectId, documentIds));
    }

    /** Joint-extraction door (one click, whole set): get-first so the write
     *  guard runs against the project the row reports; core then validates the
     *  set and dispatches one bundled extraction on the main document. The
     *  model hint is optional and forwarded as sent. */
    @PostMapping("/{id}/extract")
    public Response<DocumentInfoView> extract(@PathVariable long id,
                                              @RequestParam(required = false) String modelHint) {
        CurrentUser user = UserContext.current();
        DocSetInfoView set = coreDocSetClient.get(id);
        guard.assertCanWriteRequirement(user, set.projectId());
        return Response.builderSuccess(coreDocSetClient.extract(id, modelHint));
    }
}
