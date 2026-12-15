package com.sixbean.testpike.core.llmconfig.infrastructure.remote.client;

import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeReceipt;

/**
 * core → ai-service trial-run leg (draft-config trial run). The draft key crosses this
 * seam in memory only: it never lands in logs, receipts or event frames.
 */
public interface LlmProbeClient {

    /**
     * Trial-run one draft against the provider without persisting anything.
     *
     * @param baseUrl        endpoint under test
     * @param apiKey         effective key (draft-typed or decrypted stored)
     * @param modelName      model id under test
     * @param provider       provider label for the receipt
     * @param modelType      "chat", "embedding" or "vision"
     * @param timeoutSeconds whole-call budget from the hot-updated guardrail key
     * @param embeddingDimension draft vector width for the embedding face (sent as
     *                       the probe's {@code dimensions}, the production wire
     *                       shape); null = the provider default shape is reported
     */
    LlmProbeReceipt runProbe(String baseUrl, String apiKey, String modelName,
                             String provider, String modelType, int timeoutSeconds,
                             Integer embeddingDimension);
}
