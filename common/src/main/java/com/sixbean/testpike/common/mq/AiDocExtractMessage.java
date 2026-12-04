package com.sixbean.testpike.common.mq;

/**
 *
 * @param dimensionHint -3b targeted dimension name (nullable; whitelist
 * = the core suggester vocabulary, validated before publish —
 * arbitrary body text can never ride the message into the prompt)
 * @param chunkIds segment B directed-supplement whitelist (nullable; when
 * non-empty the consumer runs exactly one round over these
 * chunks of this document instead of the whole text — ids are
 * validated against the document's own chunk rows before the
 * message is ever published, so a foreign id cannot ride here;
 * null/empty = the historical full-document behaviour)
 * @param setId joint-extraction document set id (nullable; null = the
 * historical single-document run, byte-compatible with every pre-set
 * payload. Non-null tells the consumer to merge every member document's
 * chunks in set order (document order first, chunk seq within each
 * document) under this same generation token; the dispatch door has
 * already validated the membership)
 */
public record AiDocExtractMessage(long documentId, long projectId, long operatorId,
                                  String modelHint, String extractToken, String dimensionHint,
                                  java.util.List<Long> chunkIds, Long setId) {

    /**
     * Legacy five-argument builder kept for the two-phase migration: existing
     * producers and pre-hint payloads run with dimensionHint = null, which the
     * ai-service renders as the byte-identical plain extraction prompt.
     */
    public AiDocExtractMessage(long documentId, long projectId, long operatorId,
                               String modelHint, String extractToken) {
        this(documentId, projectId, operatorId, modelHint, extractToken, null, null, null);
    }

    /** Pre-supplement six-argument builder (two-phase migration: full-document run). */
    public AiDocExtractMessage(long documentId, long projectId, long operatorId,
                               String modelHint, String extractToken, String dimensionHint) {
        this(documentId, projectId, operatorId, modelHint, extractToken, dimensionHint, null, null);
    }

    /** Pre-set seven-argument builder (directed-supplement run without a set). */
    public AiDocExtractMessage(long documentId, long projectId, long operatorId,
                               String modelHint, String extractToken, String dimensionHint,
                               java.util.List<Long> chunkIds) {
        this(documentId, projectId, operatorId, modelHint, extractToken, dimensionHint, chunkIds, null);
    }
}
