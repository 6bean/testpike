package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.api.dto.EmbeddingCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeResult;
import com.sixbean.testpike.aiservice.llm.infrastructure.client.LlmProbeFailureException;
import com.sixbean.testpike.aiservice.llm.infrastructure.client.LlmProbeOutcome;
import com.sixbean.testpike.aiservice.llm.infrastructure.client.OpenAiCompatClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * One-shot trial run of a draft model config  (config-test face): the config dialog's
 * "test" button asks the provider directly, before anything is saved.
 * Chat drafts ride the streaming face so the receipt can show the
 * connect / first-delta / completion stage split; embedding drafts probe
 * /embeddings and report the vector shape; vision drafts ride the same chat
 * face carrying an inline tiny image content part (standard compatible
 * endpoint, never a vendor-private route). Embedding drafts carry the row's
 * declared vector width: the trial sends it as {@code dimensions} (the exact
 * production wire shape) and fails with the dim_mismatch token when the
 * provider answers a different width. Failures come back as typed
 * tokens produced inside the outbound client (never parsed from text),
 * each one carrying the provider hint the front-end pairs with a localized
 * fix path (R63). The draft key only ever enters the Authorization header:
 * it is absent from the result, from log lines and from error details.
 */
@Component
public class LlmProbeService {

    /** Guardrail default mirroring K8 llm.probe.timeout-seconds (factory 60). */
    static final int DEFAULT_TIMEOUT_SECONDS = 60;
    static final int MIN_TIMEOUT_SECONDS = 1;
    static final int MAX_TIMEOUT_SECONDS = 600;
    /** Receipt cap: enough to eyeball the reply, never a whole page. */
    static final int SAMPLE_MAX_CHARS = 600;
    /** Trial prompt: one short deterministic answer, cheap and easy to eyeball. */
    static final String PROBE_TEXT = "Reply with exactly: pong";
    /** Built-in 32x32 PNG as an inline data URL: the vision trial exercises the
     *  provider's multimodal path without referencing any external asset.
     *  Size matters, not content: several compatible providers reject an image
     *  whose smallest side is 1px ("the image length and width do not meet the
     *  model restrictions"), so a 1x1 probe read as a broken endpoint for a
     *  model that answers real screenshots fine. 32px clears every such floor
     *  observed (10px) while keeping the request body tiny. */
    static final String PROBE_IMAGE_DATA_URL =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAIAAAD8GO2jAAAALUlEQVR42mP4T2PAMGrBqAVD2AIGEsGoBaMWjFowasGoBcPTgtEqc9SCEWQBAKuE93k7oq+mAAAAAElFTkSuQmCC";

    private final ObjectMapper objectMapper;

    public LlmProbeService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Probe one draft; a refused draft never opens a socket (no paid call). */
    public LlmProbeResult probe(LlmProbeRequest draft) {
        LlmProbeResult refusal = validate(draft);
        if (refusal != null) {
            return refusal;
        }
        OpenAiCompatClient client = LlmProviderFactory.mintProbeClient(
                draft.baseUrl().trim(), draft.apiKey().trim(),
                Duration.ofSeconds(clampSeconds(draft.timeoutSeconds())), objectMapper);
        try {
            List<ChatMessage> chatMessages = isVision(draft.modelType())
                    ? List.of(ChatMessage.userVision(PROBE_TEXT, PROBE_IMAGE_DATA_URL))
                    : List.of(new ChatMessage("user", PROBE_TEXT));
            LlmProbeOutcome outcome = isEmbedding(draft.modelType())
                    ? client.probeEmbed(EmbeddingCompletionRequest.of(
                            draft.modelName().trim(), List.of("probe"),
                            positiveOrNull(draft.embeddingDimension())), draft.provider())
                    : client.probeChat(new ChatCompletionRequest(draft.modelName().trim(),
                            chatMessages, 0.0, 64, null, null, null, null, null, null),
                            draft.provider());
            if (isEmbedding(draft.modelType()) && draft.embeddingDimension() != null
                    && draft.embeddingDimension() > 0
                    && outcome.vectorDimension() != draft.embeddingDimension()) {
                // Same wire shape as production (the declared width is sent), yet the
                // provider answered a foreign width: ingest would fail the dimension
                // guard, so the trial reports it instead of going green. Both numbers
                // are named; the localized repair sentence carries the fix path (R63).
                return new LlmProbeResult(false, LlmProbeFailureException.DIM_MISMATCH,
                        "the endpoint returned " + outcome.vectorDimension()
                                + "-dimensional vectors while the draft configures "
                                + draft.embeddingDimension() + " (model="
                                + draft.modelName().trim() + ")",
                        null, null, null, null, 0, 0);
            }
            return new LlmProbeResult(true, null, null,
                    outcome.headersMs() >= 0 ? outcome.headersMs() : null,
                    outcome.firstByteMs() >= 0 ? outcome.firstByteMs() : null,
                    outcome.completeMs(), truncate(outcome.sample()),
                    outcome.promptTokens(), outcome.completionTokens());
        } catch (LlmProbeFailureException failure) {
            return new LlmProbeResult(false, failure.errorType(), failure.getMessage(),
                    null, null, null, null, 0, 0);
        }
    }

    /** Field-presence gate; messages state the missing input, never the fix UI path. */
    private static LlmProbeResult validate(LlmProbeRequest draft) {
        if (draft == null) {
            return LlmProbeResult.refused(LlmProbeFailureException.INVALID_CONFIG,
                    "no draft config was submitted for the probe");
        }
        if (draft.baseUrl() == null || draft.baseUrl().isBlank()) {
            return LlmProbeResult.refused(LlmProbeFailureException.INVALID_CONFIG,
                    "the endpoint address is empty — fill the base URL (OpenAI-compatible, "
                            + "including the /v1 path) before testing");
        }
        if (draft.apiKey() == null || draft.apiKey().isBlank()) {
            return LlmProbeResult.refused(LlmProbeFailureException.INVALID_CONFIG,
                    "the API key is empty — enter the key (or save the row first so the "
                            + "stored key is used) before testing");
        }
        if (draft.modelName() == null || draft.modelName().isBlank()) {
            return LlmProbeResult.refused(LlmProbeFailureException.INVALID_CONFIG,
                    "the model name is empty — fill the model id before testing");
        }
        return null;
    }

    private static boolean isEmbedding(String modelType) {
        return "embedding".equalsIgnoreCase(modelType == null ? "" : modelType.trim());
    }

    /** A declared width is a positive int; anything else reads as "not declared". */
    private static Integer positiveOrNull(Integer dimension) {
        return dimension == null || dimension <= 0 ? null : dimension;
    }

    private static boolean isVision(String modelType) {
        return "vision".equalsIgnoreCase(modelType == null ? "" : modelType.trim());
    }

    private static int clampSeconds(Integer requested) {
        if (requested == null) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        return Math.max(MIN_TIMEOUT_SECONDS, Math.min(MAX_TIMEOUT_SECONDS, requested));
    }

    private static String truncate(String sample) {
        if (sample == null) {
            return null;
        }
        return sample.length() <= SAMPLE_MAX_CHARS
                ? sample : sample.substring(0, SAMPLE_MAX_CHARS) + "…";
    }
}
