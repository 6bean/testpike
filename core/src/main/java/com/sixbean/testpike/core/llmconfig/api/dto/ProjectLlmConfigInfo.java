package com.sixbean.testpike.core.llmconfig.api.dto;


/**
 * Read projection of a project's model binding. {@code configRowMissing}
 * exposes the dangling case explicitly: llmConfigId is set but no
 * tp_llm_config row carries it (bypass write / deleted-under-reference), so
 * consumers can state "the row is gone" instead of reading a silent null name.
 */
public record ProjectLlmConfigInfo(Long llmConfigId, String llmConfigName, boolean configRowMissing) {
}
