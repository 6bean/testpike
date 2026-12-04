package com.sixbean.testpike.core.quality.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.quality.api.dto.QualityInsightView;
import com.sixbean.testpike.core.quality.api.dto.QualityPipelineView;
import com.sixbean.testpike.core.quality.domain.service.QualityPipelineService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/internal/quality")
public class QualityInternalController {

    private final QualityPipelineService pipelineService;

    public QualityInternalController(QualityPipelineService pipelineService) {
        this.pipelineService = pipelineService;
    }

    
    @GetMapping("/pipeline")
    public Response<QualityPipelineView> pipeline(@RequestParam(required = false) Long projectId,
                                                  @RequestParam(required = false) String month) {
        return Response.builderSuccess(pipelineService.aggregate(projectId, month));
    }

    @GetMapping("/insight")
    public Response<QualityInsightView> insight(@RequestParam(required = false) Long projectId,
                                                @RequestParam(required = false, defaultValue = "6") int months) {
        return Response.builderSuccess(pipelineService.insight(projectId, months));
    }
}
