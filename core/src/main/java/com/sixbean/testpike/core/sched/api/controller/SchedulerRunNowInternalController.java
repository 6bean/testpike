package com.sixbean.testpike.core.sched.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.sched.api.dto.SchedulerRunNowInfo;
import com.sixbean.testpike.core.sched.domain.service.SchedulerRunNowService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;


@RestController
@RequestMapping("/internal/scheduler")
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerRunNowInternalController {

    private final SchedulerRunNowService runNowService;

    public SchedulerRunNowInternalController(SchedulerRunNowService runNowService) {
        this.runNowService = runNowService;
    }

    
    @PostMapping("/run-now")
    public Response<SchedulerRunNowInfo> runNow(@RequestParam String job) {
        return Response.builderSuccess(runNowService.run(job, OperatorContext.currentOperatorId()));
    }

    
    @GetMapping("/jobs")
    public Response<Set<String>> jobs() {
        return Response.builderSuccess(runNowService.jobNames());
    }
}
