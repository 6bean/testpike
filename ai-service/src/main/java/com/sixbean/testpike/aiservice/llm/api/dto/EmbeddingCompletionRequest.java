package com.sixbean.testpike.aiservice.llm.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;


@JsonInclude(JsonInclude.Include.NON_NULL)
public record EmbeddingCompletionRequest(String model, List<String> input, Integer dimensions) {

    /** Compatibility shape: no explicit output width in the request body. */
    public EmbeddingCompletionRequest(String model, List<String> input) {
        this(model, input, null);
    }

    public static EmbeddingCompletionRequest of(String model, List<String> input) {
        return new EmbeddingCompletionRequest(model, input, null);
    }

    /**
     * Request carrying the configured vector width. OpenAI-compatible embedding
     * models whose default width differs (text-embedding-v4 defaults to 1024)
     * only return the width the vector table is bound to when dimensions is sent.
     */
    public static EmbeddingCompletionRequest of(String model, List<String> input, Integer dimensions) {
        return new EmbeddingCompletionRequest(model, input, dimensions);
    }
}
