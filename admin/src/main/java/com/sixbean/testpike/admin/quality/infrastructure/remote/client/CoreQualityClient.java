package com.sixbean.testpike.admin.quality.infrastructure.remote.client;

import com.sixbean.testpike.admin.quality.api.dto.QualityInsightOverview;
import com.sixbean.testpike.admin.quality.api.dto.QualityPipelineOverview;


public interface CoreQualityClient {

    
    QualityPipelineOverview pipeline(Long projectId, String month);

    QualityInsightOverview insight(Long projectId, int months);
}
