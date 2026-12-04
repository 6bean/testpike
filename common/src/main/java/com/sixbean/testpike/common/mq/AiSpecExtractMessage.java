package com.sixbean.testpike.common.mq;


/**
 * MQ message for a channel-B spec-extraction job (route key
 * {@code ai.spec.extract}). Identity-only payload: the chunk bodies stay on
 * the core document row and the consumer pulls them over the internal
 * endpoint, so a replayed message can never run against stale content.
 *
 * @param documentId target document row
 * @param projectId owning project (LLM routing + audit anchor)
 * @param operatorId who triggered the extraction (audit passthrough)
 * @param modelHint optional preferred model tag, null = project routing
 * @param publishToken per-trigger UUID; the consumer's duplicate-delivery
 *        dedup key (documentId + token) — a re-fire means a fresh token
 * @param locale UI locale track carried with the message: the consumer
 *        binds it to the pooled listener thread so the
 *        drafted endpoint titles and descriptions follow the originating
 *        request language instead of the model's default. An
 *        absent/unsupported tag normalises to the Chinese default, so every
 *        legacy payload keeps today's behaviour byte-for-byte.
 */
public record AiSpecExtractMessage(long documentId, long projectId, long operatorId,
                                   String modelHint, String publishToken, String locale) {

    /** The locale tag cannot ride as a Locale object; normalise the string. */
    public AiSpecExtractMessage {
        locale = com.sixbean.testpike.common.config.XLocaleResolver.normalizeTag(locale);
    }

    /** Legacy 5-arg shape without a locale: Chinese default via the canonical door. */
    public AiSpecExtractMessage(long documentId, long projectId, long operatorId,
                                String modelHint, String publishToken) {
        this(documentId, projectId, operatorId, modelHint, publishToken, null);
    }

    
    public static final String KEY_MAX_CHUNKS = "apitest.spec-extract.max-chunks";

    
    public static final int DEFAULT_MAX_CHUNKS = 50;

    /**
 * grouped-intake door key (factory on). Both the core dispatch
 * pre-check and the ai-service consumer door read this one key, so the
 * pre-check can never reject what the consumer would have grouped —
 * single source for the key literal (R40).
 */
    public static final String KEY_GROUPED_INTAKE_ENABLED = "ai.spec.grouped-intake.enabled";
}
