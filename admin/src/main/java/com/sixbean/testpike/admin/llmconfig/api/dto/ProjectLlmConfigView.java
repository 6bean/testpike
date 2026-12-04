package com.sixbean.testpike.admin.llmconfig.api.dto;

import java.util.List;


public record ProjectLlmConfigView(Long llmConfigId, String llmConfigName,
                                   boolean configRowMissing,
                                   List<LlmOption> options) {

    /** Legacy three-arg shape: no explicit dangling signal. */
    public ProjectLlmConfigView(Long llmConfigId, String llmConfigName, List<LlmOption> options) {
        this(llmConfigId, llmConfigName, false, options);
    }
}
