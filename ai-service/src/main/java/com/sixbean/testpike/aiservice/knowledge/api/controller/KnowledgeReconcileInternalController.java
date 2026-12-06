package com.sixbean.testpike.aiservice.knowledge.api.controller;

import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeRebuildRunView;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildRun;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildRunner;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeReconcileService;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequestMapping("/internal/knowledge")
public class KnowledgeReconcileInternalController {

    private final KnowledgeReconcileService reconcileService;
    private final KnowledgeRebuildRunner rebuildRunner;

    public KnowledgeReconcileInternalController(KnowledgeReconcileService reconcileService,
                                               KnowledgeRebuildRunner rebuildRunner) {
        this.reconcileService = reconcileService;
        this.rebuildRunner = rebuildRunner;
    }

    
    @PostMapping("/reconcile")
    public Response<KnowledgeReconcileResult> reconcile() {
        return Response.builderSuccess(reconcileService.reconcile());
    }

    
    @PostMapping("/rebuild")
    public Response<KnowledgeReconcileResult> rebuild() {
        return Response.builderSuccess(reconcileService.rebuildAll());
    }

    /**
     * Starts a full rebuild off the request thread and answers the run token
     * at once. {@code forceAll=true} re-embeds every active document even when
     * nothing changed. A second start while one run is in flight answers that
     * same run, so a double click never doubles the embedding work.
     */
    @PostMapping("/rebuild/async")
    public Response<KnowledgeRebuildRunView> rebuildAsync(
            @RequestParam(defaultValue = "false") boolean forceAll) {
        return Response.builderSuccess(KnowledgeRebuildRunView.of(rebuildRunner.start(forceAll)));
    }

    /** Snapshot of one run: status plus the rebuild summary once it finished. */
    @GetMapping("/rebuild/runs/{runToken}")
    public Response<KnowledgeRebuildRunView> rebuildRun(@PathVariable String runToken) {
        KnowledgeRebuildRun run = rebuildRunner.latest();
        if (run == null || !run.runToken().equals(runToken)) {
            return Response.builderSuccess(null);
        }
        return Response.builderSuccess(KnowledgeRebuildRunView.of(run));
    }

    /** Cursor window of the run's process events (row id is the cursor). */
    @GetMapping("/rebuild/events")
    public Response<List<TaskProcessEvent>> rebuildEvents(@RequestParam String runToken,
                                                         @RequestParam(defaultValue = "0") long cursor,
                                                         @RequestParam(defaultValue = "200") int limit) {
        return Response.builderSuccess(rebuildRunner.events(runToken, cursor, limit));
    }
}
