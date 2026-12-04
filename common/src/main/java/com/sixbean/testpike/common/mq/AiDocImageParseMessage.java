package com.sixbean.testpike.common.mq;

/**
 * Dispatch payload for the async image-document transcription queue
 * (routing key ai.doc.image-parse, exchange testpike.events).
 * <p>
 * An image upload lands its row at status 0 with a freshly minted generation
 * token and publishes exactly one of these messages after the upload
 * transaction commits. The consumer side writes the transcription back
 * through the internal parse-result door, which only accepts a write-back
 * while the row still carries THIS token — so a superseded generation (the
 * user re-submitted while an old transcription was in flight) can never
 * overwrite the newer run.
 *
 * @param documentId  tp_document row id awaiting transcription
 * @param projectId   owning project, carried for audit/routing parity with
 *                    the extraction message
 * @param operatorId  uploader id, recorded on any drop/skip audit
 * @param parseToken  generation token minted at upload time; the write-back
 *                    door compares it against the row's current value
 * @param imageAssetId {@code tp_document_image} row when this message carries
 *                    one embedded-picture semantic transcription (>0); 0 keeps
 *                    the legacy whole-document verbatim branch — one queue
 *                    serves both legs, never a second pipeline (R40)
 */
public record AiDocImageParseMessage(long documentId, long projectId, long operatorId,
                                     String parseToken, long imageAssetId) {

    /**
     * Legacy four-arg spelling of a whole-document message: the document
     * branch is defined by {@code imageAssetId = 0}, so producers written
     * before the asset leg stay byte-identical.
     */
    public AiDocImageParseMessage(long documentId, long projectId, long operatorId,
                                  String parseToken) {
        this(documentId, projectId, operatorId, parseToken, 0L);
    }

    /** Routing key single source: producers and the queue config both read this. */
    public static final String ROUTING_KEY = "ai.doc.image-parse";
}
