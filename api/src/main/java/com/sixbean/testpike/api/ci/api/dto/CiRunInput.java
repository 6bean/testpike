package com.sixbean.testpike.api.ci.api.dto;

import java.util.List;
import java.util.Map;


public record CiRunInput(Long batch, String profile, Long projectId, Long envId,
                         Map<String, String> envOverrides, List<CiChangeRef> changedRefs) {

    /**
     * Compatibility form for callers without a change context: the batch
     * runs all members exactly as before when refs are absent.
     */
    public CiRunInput(Long batch, String profile, Long projectId, Long envId,
                      Map<String, String> envOverrides) {
        this(batch, profile, projectId, envId, envOverrides, null);
    }
}
