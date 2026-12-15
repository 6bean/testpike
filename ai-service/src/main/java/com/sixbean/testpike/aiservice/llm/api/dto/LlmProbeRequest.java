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
 *                       "embedding" probes /embeddings; "vision" rides the chat
 *                       face with an inline tiny image content part
 * @param timeoutSeconds whole-call budget for this probe; null = the guardrail
 *                       default (llm.probe.timeout-seconds, factory 60)
 * @param embeddingDimension vector width the draft row declares (embedding face
 *                          only): sent as the request's {@code dimensions} so the
 *                          trial runs the same wire shape production uses, and the
 *                          returned width is compared against it (a mismatch is a
 *                          typed failure, never a silent green). Null = not
 *                          declared, the probe reports the provider default shape.
 */
public record LlmProbeRequest(String baseUrl, String apiKey, String modelName,
                              String provider, String modelType, Integer timeoutSeconds,
                              Integer embeddingDimension) {

    /** Pre-dimension shape: callers without a declared width probe the default face. */
    public LlmProbeRequest(String baseUrl, String apiKey, String modelName,
                           String provider, String modelType, Integer timeoutSeconds) {
        this(baseUrl, apiKey, modelName, provider, modelType, timeoutSeconds, null);
    }
}
