package com.sixbean.testpike.aiservice.llm.domain;

import java.util.List;


public record LlmChatResult(
        String content,
        String provider,
        String model,
        int promptTokens,
        int completionTokens,
        long latencyMs,
        List<LlmToolCall> toolCalls,
        int cachedTokens,
        String reasoningContent) {

    /**
     * Pre-reasoning shape kept for every existing producer: providers that do
     * not emit chain-of-thought honestly carry null (never replayed upstream).
     */
    public LlmChatResult(String content, String provider, String model,
                         int promptTokens, int completionTokens, long latencyMs,
                         List<LlmToolCall> toolCalls, int cachedTokens) {
        this(content, provider, model, promptTokens, completionTokens, latencyMs,
                toolCalls, cachedTokens, null);
    }

    public LlmChatResult(String content, String provider, String model,
                         int promptTokens, int completionTokens, long latencyMs) {
        this(content, provider, model, promptTokens, completionTokens, latencyMs, null, 0, null);
    }

    public LlmChatResult(String content, String provider, String model,
                         int promptTokens, int completionTokens, long latencyMs,
                         List<LlmToolCall> toolCalls) {
        this(content, provider, model, promptTokens, completionTokens, latencyMs, toolCalls, 0, null);
    }
}
