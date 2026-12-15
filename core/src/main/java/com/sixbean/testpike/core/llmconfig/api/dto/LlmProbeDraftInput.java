package com.sixbean.testpike.core.llmconfig.api.dto;

/**
 * Draft model-config values submitted by the config dialog for a trial run
 * (draft-config trial run). Nothing here is persisted: the row is probed as typed.
 *
 * @param configId   edit-mode anchor (existing row whose stored key backfills
 *                   an empty draft key); null = unsaved create-mode draft
 * @param provider   provider label carried to the receipt
 * @param modelName  model id under test
 * @param apiKey     live draft key; blank + configId fills from the stored
 *                   ciphertext, blank + no configId is refused (R63)
 * @param baseUrl    OpenAI-compatible endpoint including the /v1 path
 * @param modelType  1 = generation (chat face), 2 = embedding,
 *                   3 = vision (chat face with an inline image part); null = 1
 * @param embeddingDimension draft vector width for the embedding face: forwarded
 *                   to ai-service as the probe's declared dimensions, so the
 *                   trial runs the production wire shape and a foreign returned
 *                   width fails as dim_mismatch; null = report the default shape
 */
public record LlmProbeDraftInput(Long configId, String provider, String modelName,
                                 String apiKey, String baseUrl, Integer modelType,
                                 Integer embeddingDimension) {

    /** Pre-dimension shape: a draft without a declared width probes the default face. */
    public LlmProbeDraftInput(Long configId, String provider, String modelName,
                              String apiKey, String baseUrl, Integer modelType) {
        this(configId, provider, modelName, apiKey, baseUrl, modelType, null);
    }
}
