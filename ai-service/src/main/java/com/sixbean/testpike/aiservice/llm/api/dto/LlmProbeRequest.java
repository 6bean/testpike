package com.sixbean.testpike.aiservice.llm.api.dto;

/**
 * Draft model-config carried to the ai-service probe face: the values
 * currently typed in the config dialog, deliberately NOT persisted anywhere.
 *
 * @param baseUrl        OpenAI-compatible endpoint including the /v1 path
 * @param apiKey         live draft secret — memory-only, used to mint the
 *                       Authorization header and never echoed back
 * @param modelName      model id under test
 * @param provider       provider label for the receipt ("openai", ...)
 * @param modelType      "chat" (default) probes /chat/completions streaming;
 *                       "embedding" probes /embeddings
 * @param timeoutSeconds whole-call budget for this probe; null = the guardrail
 *                       default (llm.probe.timeout-seconds, factory 60)
 */
public record LlmProbeRequest(String baseUrl, String apiKey, String modelName,
                              String provider, String modelType, Integer timeoutSeconds) {
}
