package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.ChunkContextView;
import com.sixbean.testpike.admin.ai.api.dto.ConfirmExtractionRequest;
import com.sixbean.testpike.admin.ai.api.dto.ConfirmExtractionResultView;
import com.sixbean.testpike.admin.ai.api.dto.ResolveExtractionConflictRequest;
import com.sixbean.testpike.admin.ai.api.dto.DocumentCategoryRequest;
import com.sixbean.testpike.admin.ai.api.dto.DocumentChunkView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentUsageSwitchesRequest;
import com.sixbean.testpike.admin.ai.api.dto.ExtractRequest;
import com.sixbean.testpike.admin.ai.api.dto.ExtractionEventView;
import com.sixbean.testpike.admin.ai.api.dto.ExtractionPreviewView;
import com.sixbean.testpike.admin.ai.api.dto.ImageAssetRerunReceiptView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkOcrTextView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkQueueView;
import com.sixbean.testpike.admin.project.api.dto.PageView;

import java.util.List;


public interface CoreDocumentClient {

 
    /** Upload seam carrying the optional document-set id to the single core
     *  gate (DocSetService.requireSetForUpload decides; the facade never
     *  re-checks ownership — one verdict source, no second check per door). */
    DocumentInfoView upload(long projectId, byte[] file, String fileName, String category,
                            Long setId);

    default DocumentInfoView upload(long projectId, byte[] file, String fileName, String category) {
        return upload(projectId, file, fileName, category, null);
    }

    
    default DocumentInfoView upload(long projectId, byte[] file, String fileName) {
        return upload(projectId, file, fileName, null, null);
    }

    /** Document list inside one project: status filter + name keyword +
     *  exact category filter + paging. The optional sort pair forwards to the
     *  core column whitelist (single gate). */
    PageView<DocumentInfoView> list(long projectId, Integer status, String keyword, String category,
                                    Long setId, int page, int size, String sortBy, String sortDir);

    
    DocumentInfoView get(long id);

    
    default void delete(long id) {
        delete(id, false, false);
    }

    /**
     * Deletes the document; the knowledge copies derived from it always leave
     * with it, requirement points and linked cases only when the matching flag
     * is on. The core service owns the single decision.
     */
    void delete(long id, boolean deleteRequirements, boolean deleteCases);

    /** Impact preview of a document delete (requirement / case / knowledge counts). */
    com.sixbean.testpike.admin.ai.api.dto.DocumentDeletionImpactView deletionImpact(long id);

    /** In-place category edit (field-level PATCH under the row lock; stale token=40901). */
    DocumentInfoView updateCategory(long id, DocumentCategoryRequest request);

    /** Usage-switch group edit (all three values required, same row lock). */
    DocumentInfoView updateUsageSwitches(long id, DocumentUsageSwitchesRequest request);

    
    DocumentInfoView extract(long id, ExtractRequest request);

    /** Explicit user cancel of a running extraction (core rotates the generation token and
 * settles the row back to parsed with the cancel reason; "nothing running" = 409 honest
 * rejection, self-recovery lane). */
    DocumentInfoView cancelExtraction(long id);

    /** Re-submit the async transcription of a failed image document. */
    DocumentInfoView reparseImage(long id);

    
    ExtractionPreviewView extraction(long id, int page, int size);

    /** Cursor window of the run's process events , read-only
 * observation face; limit=null defers to the core hot key). */
    List<ExtractionEventView> extractionEvents(long id, long cursor, Integer limit);

    /** Optional historical run token replays that run (revisit door). */
    List<ExtractionEventView> extractionEvents(long id, long cursor, Integer limit, String runToken);

    /** Run-history revisit door of the extraction process tail (R67). */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> extractionRuns(long id, Integer limit);

    /** segment C1: cursor window of the newest channel-B spec-extraction
 * attempt (ledger-resolved run anchor, fail-soft empty window). */
    List<ExtractionEventView> specExtractionEvents(long id, long cursor, Integer limit);

    /** Spec tail window with an optional historical run token (revisit door). */
    List<ExtractionEventView> specExtractionEvents(long id, long cursor, Integer limit,
                                                   String runToken);

    /** Run history of one document's spec extraction process ledger. */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> specExtractionRuns(long id,
                                                                                 Integer limit);

    /** Tail window of the newest image-document transcription attempt
     *  (ledger-anchored run, fail-soft empty window). */
    List<ExtractionEventView> imageParseEvents(long id, long cursor, Integer limit);

    /** Image-parse tail window with an optional historical run token. */
    List<ExtractionEventView> imageParseEvents(long id, long cursor, Integer limit,
                                               String runToken);

    /** Run history of one document's image transcription process ledger. */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> imageParseRuns(long id,
                                                                             Integer limit);

    /** All source chunks of one document in order (AP-4 evidence-anchor read
     *  surface; core already enforces project-agnostic row shape here, the
     *  permission gate sits on the admin controller). */
    List<DocumentChunkView> chunks(long id);

    /**
 * WR batch segment C: context door of one source chunk (requested chunk
 * verbatim + preceding neighbours + position marker). A foreign or stale
 * chunk id comes back as core's honest refusal — the admin bridge passes it
 * through and never re-probes ownership via the full chunk list.
 */
    ChunkContextView chunkContext(long id, long chunkId);

    
    ConfirmExtractionResultView confirmExtraction(long id, ConfirmExtractionRequest request);

    /** Adoption door for one booked conflict card: the chosen document's
     * expression is copied verbatim onto the requirement and the card stays
     * in the preview marked adopted (never deleted). Core refuses an unknown
     * title or a foreign document id naming the offending value; a replay of
     * the same decision writes nothing. */
    void resolveExtractionConflict(long id, ResolveExtractionConflictRequest request);

    /** Full-store confirm : core
 * enumerates the whole preview itself, so a paged viewer can never cap
 * what lands. No body; idempotent replay skips every anchored item. */
    ConfirmExtractionResultView confirmAllExtraction(long id);

    /**
     * Paged read of one document's picture-text confirmation queue (core owns
     * the confidence ordering, page/size clamping and the unknown-status
     * refusal naming the offending value; the bridge only forwards).
     */
    ImageLinkQueueView imageLinkQueue(long id, String status, int page, int size);

    /** One-click confirm door; core refuses foreign/already-decided rows. */
    void confirmImageLink(long id, long linkId);

    /** One-click refuse door; same ledger-side ownership guard as confirm. */
    void rejectImageLink(long id, long linkId);

    /**
     * Original-picture url of one queue row (the clicked picture name): core
     * resolves the row's asset, checks the row belongs to this document and
     * signs a short-lived GET url; the bridge only forwards.
     */
    String imageLinkViewUrl(long id, long linkId);

    /**
     * Reviewer supplement of one queue row's picture: the text lands on the
     * asset row and feeds downstream generation; a blank text clears it.
     */
    String saveImageLinkSupplement(long id, long linkId, String supplement);

    /**
     * Archived OCR text of one queue row's picture: the comparison window's text
     * tab asks for the one row under review. Core answers the archived text, or
     * an honest failure state with its named reason, and refuses rows that do
     * not belong to this document.
     */
    ImageLinkOcrTextView imageLinkOcrText(long id, long linkId);

    /**
     * Single-picture rerun of one queue row: only this picture goes back to
     * pending and is dispatched again, the rest of the document stays as it is.
     * Core decides whether the row may start again (a picture already in flight
     * is refused by name) and answers the receipt of the run it just started.
     */
    ImageAssetRerunReceiptView rerunImageLinkTranscription(long id, long linkId);
}
