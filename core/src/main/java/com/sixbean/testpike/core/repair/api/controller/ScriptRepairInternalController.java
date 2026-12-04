package com.sixbean.testpike.core.repair.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.repair.api.dto.RepairAnswerInput;
import com.sixbean.testpike.core.repair.api.dto.ScriptRepairItem;
import com.sixbean.testpike.core.repair.api.dto.ScriptRepairRecordInput;
import com.sixbean.testpike.core.repair.api.dto.TrialRepairTaskInput;
import com.sixbean.testpike.core.repair.domain.component.RepairAnswerDoor;
import com.sixbean.testpike.core.repair.domain.service.ScriptRepairService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequestMapping("/internal/script-repairs")
public class ScriptRepairInternalController {

    private final ScriptRepairService scriptRepairService;
    private final RepairAnswerDoor repairAnswerDoor;
    /** Shared process-event window door (single source; no repair-specific reader). */
    private final TaskEventWindowReader taskEvents;

    public ScriptRepairInternalController(ScriptRepairService scriptRepairService,
                                          RepairAnswerDoor repairAnswerDoor,
                                          TaskEventWindowReader taskEvents) {
        this.scriptRepairService = scriptRepairService;
        this.repairAnswerDoor = repairAnswerDoor;
        this.taskEvents = taskEvents;
    }

    
    @PostMapping
    public Response<ScriptRepairItem> record(@RequestBody ScriptRepairRecordInput input) {
        return Response.builderSuccess(scriptRepairService.record(input));
    }

    
    @GetMapping("/rounds")
    public Response<Long> rounds(@RequestParam long caseId) {
        return Response.builderSuccess(scriptRepairService.countRoundsWithin24h(caseId));
    }

    
    @PostMapping("/trial-task")
    public Response<Long> trialTask(@RequestBody TrialRepairTaskInput input) {
        return Response.builderSuccess(scriptRepairService.trialTask(input));
    }

    
    /**
     * Operator answer to a repair clarification card: books the answer frame
     * and triggers the resumed repair round on the failure route.
     */
    @PostMapping("/answer")
    public Response<Boolean> answer(@RequestBody RepairAnswerInput input) {
        return Response.builderSuccess(
                repairAnswerDoor.submit(input.caseId(), input.answer(), input.operatorId()));
    }

    /**
     * Question-card window of one case's repair face: the newest run of the
     * repair partition for the case anchor (the ask frame lands in the run it
     * parked, the answer frame in the next one, so the reader resolves the run
     * token itself). Read-only observation door; the admin bridge resolves the
     * case's project before any row leaves the server.
     */
    @GetMapping("/cases/{caseId}/process-events")
    public Response<List<TaskEventRow>> processEvents(@PathVariable long caseId,
                                                      @RequestParam(defaultValue = "0") long cursor,
                                                      @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(taskEvents.sinceLatestRun(
                RepairAnswerDoor.JOB_KIND_STEPS_REPAIR, String.valueOf(caseId), cursor, limit));
    }

    @GetMapping
    public Response<PageResult<ScriptRepairItem>> list(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long caseId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Response.builderSuccess(scriptRepairService.list(projectId, caseId, page, size));
    }
}
