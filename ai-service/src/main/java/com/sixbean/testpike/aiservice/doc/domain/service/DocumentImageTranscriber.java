package com.sixbean.testpike.aiservice.doc.domain.service;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;

/**
 * Two-level image-document transcription: the
 * primary leg asks the configured vision model for a verbatim markdown
 * transcription (tables as GitHub-flavoured markdown, illegible spots marked,
 * original language kept); when vision is switched off or unconfigured, or
 * the vision leg itself fails, the fallback leg routes through the shared
 * OCR reader plus grid assembler and keeps the provenance markers.
 * <p>Never inline a model call in an upload request — this service runs on
 * the ai.doc.image-parse consumer side only.
 */
public interface DocumentImageTranscriber {

    /**
     * Transcribe one image document. A failure outcome names every leg that
     * refused and the tunable keys behind them; an empty success is not a
     * legal answer.
     *
     * @param documentId tp_document row carrying the image original
     * @param projectId  owning project for LLM routing and call accounting
     * @param parseToken run token of this generation — every run lands its
     *                   kickoff / per-leg / terminal frame trio on the shared
     *                   process-event door keyed by it, so the row-level
     *                   revisit entry can replay the run after it sealed
     */
    ImageTranscribeOutcome transcribe(long documentId, long projectId, String parseToken);

    /**
     * Summarize one embedded prototype picture into a structured card
     * (page name / navigation / field list / actions / validation hints).
     * Vision-only by contract: OCR line dumps cannot express page structure,
     * so an unavailable or empty vision answer is an honest refusal naming
     * the settings keys and the operator entry point, never a disguised
     * verbatim dump. Provenance on success is {@code vision-summary}.
     *
     * @param imageAssetId tp_document_image row carrying the harvested bytes
     * @param projectId    owning project for LLM routing and call accounting
     * @param parseToken   run token keyed on the shared process-event door
     */
    ImageTranscribeOutcome transcribeAsset(long imageAssetId, long projectId, String parseToken);
}
