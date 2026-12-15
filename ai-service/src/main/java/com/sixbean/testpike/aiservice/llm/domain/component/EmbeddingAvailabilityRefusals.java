package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single source of the two "embedding cannot run" refusals.
 *
 * The fallback chain and the provider factory hit the same wall (mock stand-in
 * mode, or no enabled embedding endpoint for the project) and the grounding
 * service splits those expected installation states from real faults by
 * recognising the shipped sentence. Owning both the wording and the
 * recognition shape in one place is what keeps producer and consumer from
 * drifting apart: before this fold the mock sentence was duplicated verbatim
 * in two classes, and a third class matched a substring of it by hand.
 *
 * The English sentence is the readable fallback carried on the wire. The
 * screen renders {@code errors.embedding.availability.*} from the locale
 * resources (message_key channel of the error contract), so the Chinese
 * sentence an operator reads stayed byte-identical after the code face moved
 * to English.
 */
public final class EmbeddingAvailabilityRefusals {

    /** Mock stand-in mode is on: no embedding endpoint will ever answer. */
    public static final String MOCK_MODE =
            "Embedding is unavailable: the AI layer runs in mock mode. Set llm.mock-enabled=false"
                    + " and enable at least one embedding-type model in the model catalogue; that"
                    + " flag is assembled at startup, so rebuild the ai-service container"
                    + " (docker compose up -d ai-service) for it to take effect.";

    /** No embedding endpoint is enabled for this project. */
    public static final String NO_PROVIDER =
            "No embedding provider is configured: enable at least one embedding-type model in"
                    + " System settings - Model catalogue, or set llm.embedding.base-url.";

    /** Contract keys resolved against both locale resources by the UI error fold. */
    public static final String KEY_MOCK_MODE = "embedding.availability.mockMode";
    public static final String KEY_NO_PROVIDER = "embedding.availability.noProvider";

    /**
     * Fragments that mark a cause message as one of the two expected-state
     * refusals: consumers then notice once per project instead of warning on
     * every turn. The list is private because the sentences above are the only
     * producers allowed to carry these marks.
     */
    private static final String[] CONFIG_STATE_MARKS = {
            "runs in mock mode", "No embedding provider",
            // Provider reply when the configured embedding row names a model its
            // endpoint does not serve (e.g. a chat-only subscription gateway):
            // deterministic configuration state, not a transient retrieval fault.
            "Model not exist"};

    private EmbeddingAvailabilityRefusals() {
    }

    /** Refusal thrown while the AI layer stands in for a real provider. */
    public static ServiceException mockMode() {
        return new ServiceException(MOCK_MODE, BizErrorCode.AI_PROVIDER_ERROR)
                .withMessageKey(KEY_MOCK_MODE);
    }

    /** Refusal thrown when the routing chain resolves to no embedding endpoint. */
    public static ServiceException noProvider() {
        return new ServiceException(NO_PROVIDER, BizErrorCode.AI_PROVIDER_ERROR)
                .withMessageKey(KEY_NO_PROVIDER);
    }

    /** True when the message is one of the two expected-state refusals above. */
    public static boolean isConfigState(String message) {
        if (message == null) {
            return false;
        }
        for (String mark : CONFIG_STATE_MARKS) {
            if (message.contains(mark)) {
                return true;
            }
        }
        return false;
    }
}
