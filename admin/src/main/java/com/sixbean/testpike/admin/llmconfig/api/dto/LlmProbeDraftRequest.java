package com.sixbean.testpike.admin.llmconfig.api.dto;

/**
 * Trial-run payload from the model-config dialog (draft-config trial run).
 * Field names are byte-aligned with the core input record — one contract,
 * two modules, no second vocabulary. Nothing here is persisted: the typed
 * draft is probed as-is; a blank key plus configId backfills from the
 * stored ciphertext inside core, a blank key without configId is refused.
 *
 * @param configId  edit-mode anchor (existing row id); null = create-mode draft
 * @param provider  provider label carried to the receipt
 * @param modelName model id under test
 * @param apiKey    live draft key typed in the dialog; may be blank in edit mode
 * @param baseUrl   OpenAI-compatible endpoint including the /v1 path
 * @param modelType 1 = generation (chat face), 2 = embedding,
 *                  3 = vision (chat face with an inline image part); null = 1
 * @param embeddingDimension draft vector width for the embedding face, forwarded
 *                  to core so the trial sends the production {@code dimensions}
 *                  shape and a foreign returned width fails as dim_mismatch
 */
public record LlmProbeDraftRequest(Long configId, String provider, String modelName,
                                   String apiKey, String baseUrl, Integer modelType,
                                   Integer embeddingDimension) {
}
