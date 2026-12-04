package com.sixbean.testpike.admin.llmconfig.infrastructure.remote.client;


public record ProjectLlmConfigRef(Long llmConfigId, String llmConfigName, boolean configRowMissing) {

    /** Legacy two-arg shape: a resolved (or empty) binding is never dangling. */
    public ProjectLlmConfigRef(Long llmConfigId, String llmConfigName) {
        this(llmConfigId, llmConfigName, false);
    }
}
