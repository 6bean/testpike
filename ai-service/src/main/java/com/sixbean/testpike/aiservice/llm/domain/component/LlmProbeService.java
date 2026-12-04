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
 * /embeddings and report the vector shape. Failures come back as typed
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
            LlmProbeOutcome outcome = isEmbedding(draft.modelType())
                    ? client.probeEmbed(EmbeddingCompletionRequest.of(
                            draft.modelName().trim(), List.of("probe")), draft.provider())
                    : client.probeChat(new ChatCompletionRequest(draft.modelName().trim(),
                            List.of(new ChatMessage("user", "Reply with exactly: pong")),
                            0.0, 64, null, null, null, null, null, null), draft.provider());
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
