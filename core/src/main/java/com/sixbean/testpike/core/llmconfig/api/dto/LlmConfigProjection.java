package com.sixbean.testpike.core.llmconfig.api.dto;

/**
 * Read-only projection of one model-configuration row for the dialog pass-through door.
 *
 * <p>The row answer for "which model and parameters does config id X bind" without ever
 * carrying credential material: this record has no key field of any kind (the key is not
 * returned masked, it is absent from the shape), only a boolean telling whether a key is
 * configured at all.
 *
 * @param keyConfigured true when the row stores a provider key; the value never leaves the vault
 */
public record LlmConfigProjection(long id, String name, String provider, String modelName,
                                  String baseUrl, int modelType, int promptLimitTokens,
                                  String tokenizerFamily, int status, int isDefault,
                                  String description, boolean keyConfigured) {

    /** Derives the projection from the full row; the masked placeholder is read as a flag only. */
    public static LlmConfigProjection from(LlmConfigInfo row) {
        return new LlmConfigProjection(row.id(), row.name(), row.provider(), row.modelName(),
                row.baseUrl(), row.modelType(), row.promptLimitTokens(), row.tokenizerFamily(),
                row.status(), row.isDefault(), row.description(), row.apiKeyMasked() != null);
    }
}
