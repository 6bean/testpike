package com.sixbean.testpike.aiservice.doc.api.dto;

/**
 * Verdict of one image-document transcription run. The two success/failure
 * shapes stay separate so the consumer can never fold an honest refusal into
 * a silent empty document: a failure carries the named reasons (which legs
 * failed, what the operator can change).
 *
 * @param success    true only when markdown is fit to enter the chunk chain
 * @param markdown   transcribed markdown text (null unless success)
 * @param errorMsg   human-readable failure reasons naming each leg (null on success)
 * @param sourceType which transcription leg produced the markdown on success
 *                   (vision-transcribe / ocr-transcribe); null on refusal —
 *                   the booking door records no provenance for a failed run
 * @param summaryJson validated structure of the answer (null when the model
 *                   wrote free text or the leg is not structured); the text
 *                   in {@code markdown} is its rendering, never a second fact
 * @param ocrText    plain OCR text layer archived with the summary (null when
 *                   collection is off or the engine produced nothing)
 * @param ocrEngine  identifier of the engine that read the picture (null
 *                   unless a read was attempted)
 * @param ocrStatus  1 = text archived, 2 = engine produced no usable text,
 *                   3 = engine read failed (null when no read was attempted)
 * @param ocrError   named reason behind status 2 or 3 (null when archived)
 */
public record ImageTranscribeOutcome(boolean success, String markdown, String errorMsg,
                                     String sourceType, String summaryJson,
                                     String ocrText, String ocrEngine,
                                     Integer ocrStatus, String ocrError) {

    /** Archive status: the OCR text layer was captured. */
    public static final int OCR_ARCHIVED = 1;
    /** Archive status: the engine ran but returned no usable text. */
    public static final int OCR_EMPTY = 2;
    /** Archive status: the engine read itself failed. */
    public static final int OCR_FAILED = 3;

    /**
     * Success factory: the winning leg must name itself so the provenance
     * booking can never be silently dropped by a later refactor.
     */
    public static ImageTranscribeOutcome ok(String markdown, String sourceType) {
        return new ImageTranscribeOutcome(true, markdown, null, sourceType, null,
                null, null, null, null);
    }

    /** Success with the validated structure the text was rendered from. */
    public static ImageTranscribeOutcome ok(String markdown, String sourceType, String summaryJson) {
        return new ImageTranscribeOutcome(true, markdown, null, sourceType, summaryJson,
                null, null, null, null);
    }

    public static ImageTranscribeOutcome fail(String errorMsg) {
        return new ImageTranscribeOutcome(false, null, errorMsg, null, null,
                null, null, null, null);
    }

    /** Same verdict, now carrying the OCR text layer of this run. */
    public ImageTranscribeOutcome withOcr(String text, String engine, Integer status, String error) {
        return new ImageTranscribeOutcome(success, markdown, errorMsg, sourceType, summaryJson,
                text, engine, status, error);
    }
}
