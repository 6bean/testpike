package com.sixbean.testpike.common.idempotent;

/**
 * Single source for the image-transcription consume/dedup key grammar
 * (ai.doc.image-parse chain). Same posture as {@link ExtractDedupKeys}: the
 * consumer computes the dedup key for the consume lock while the
 * {@code @Idempotent} annotation on the runner evaluates the very same
 * composition — an inline literal in both places would be a second spelling
 * of the layout (R40), and a drift between them silently breaks dedup.
 * <p>Storage layout: consume lock at
 * {@code lock:mq-consume:ai-doc-image-parse:{docId}:{parseToken}}, replay /
 * in-flight idempotent markers on the same business key.
 */
public final class ImageParseDedupKeys {

    /** Dedup-domain segment shared by the consumer lock and the runner marker. */
    public static final String DEDUP_DOMAIN = "ai-doc-image-parse";

    /**
     * Storage-key prefix shared by every generation of the same document
     * ({@code ai-doc-image-parse:{docId}}) — also the audit-row prefix the
     * consumer writes on duplicate_drop / entity_gone_skip.
     */
    public static String lockKeyPrefix(long documentId) {
        return DEDUP_DOMAIN + ":" + documentId;
    }

    /** Idempotent dedup key of one transcription generation ({@code domain:docId:token}). */
    public static String dedupKey(long documentId, String parseToken) {
        return lockKeyPrefix(documentId) + ":" + parseToken;
    }

    /**
     * Asset dimension of the same grammar: embedded-picture messages of one
     * generation stay mutually distinct ({@code domain:docId:asset-{id}:token})
     * while a document-branch message ({@code imageAssetId = 0}) resolves to
     * the byte-identical legacy key, so in-flight messages keep deduping
     * across the upgrade.
     */
    public static String dedupKey(com.sixbean.testpike.common.mq.AiDocImageParseMessage message) {
        return lockKeyPrefixFor(message) + ":" + message.parseToken();
    }

    /** Audit/lock prefix of any message shape: document family stays {@code domain:docId}. */
    public static String lockKeyPrefixFor(
            com.sixbean.testpike.common.mq.AiDocImageParseMessage message) {
        return message.imageAssetId() > 0
                ? lockKeyPrefix(message.documentId()) + ":asset-" + message.imageAssetId()
                : lockKeyPrefix(message.documentId());
    }

    private ImageParseDedupKeys() {
    }
}
