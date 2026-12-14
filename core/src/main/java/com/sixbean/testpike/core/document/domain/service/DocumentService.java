package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;

import java.util.List;
import java.util.Map;


public interface DocumentService {

    
    DocumentInfo upload(long operatorId, long projectId, String filename, byte[] content,
                        String category);

    /**
     * Upload variant that books the new document straight into a document set
     * (extension-round grouping). The set verdict is delegated to the single
     * gate {@code DocSetService.requireSetForUpload} before anything is
     * written: null setId behaves exactly like the five-argument path, a
     * foreign or unknown set id is refused naming both sides and no row is
     * booked. Every doc.upload facade (admin, internal, MCP) must route
     * through this method with its optional set id - no second check per
     * facade.
     */
    DocumentInfo upload(long operatorId, long projectId, String filename, byte[] content,
                        String category, Long setId);

 
    DocumentInfo get(long id);

    /**
     * Internal parse-result door of the image transcription chain: applies the
     * transcribed markdown (or the honest failure) to a still-parsing document
     * row only while its generation token matches; returns false when the row
     * is already terminal or the token was superseded by a re-submit — the row
     * stays untouched, no second write path exists.
     */
    /**
     * Five-arg legacy shape: writers that carry no transcription provenance
     * send a null source type (nothing is booked on the route column).
     */
    default boolean applyImageParseResult(long documentId, String parseToken, boolean success,
                                          String markdown, String errorMsg) {
        return applyImageParseResult(documentId, parseToken, success, markdown, errorMsg, null);
    }

    /**
     * Parse-result door with transcription provenance. {@code sourceType} must
     * be one of the CHECK-pinned route values (vision-transcribe /
     * ocr-transcribe / raster-pdf) or null; an off-list value is refused at
     * the door naming the input, the row stays untouched. An accepted
     * success write-back lands the value on tp_document.transcribe_route.
     */
    boolean applyImageParseResult(long documentId, String parseToken, boolean success,
                                  String markdown, String errorMsg, String sourceType);

    /**
     * Write-back door of the embedded-picture asset channel. Books one
     * transcription run onto its tp_document_image row: the row state is the
     * guard (pending/failed accept a receipt, done is terminal so a late
     * duplicate never overwrites a booked summary), and {@code sourceType}
     * must be one of the asset legs (vision-summary / ocr-derived) or null —
     * an off-list value is refused naming the input. Returns false when no
     * row moved (asset gone or already booked).
     */
    default boolean applyImageAssetParseResult(long assetId, boolean success,
                                               String summary, String errorMsg, String sourceType) {
        return applyImageAssetParseResult(assetId, null, success, summary, null, errorMsg, sourceType);
    }

    /**
     * Same booking door, carrying the validated structure the summary text was
     * rendered from. A caller without a structure books it as absent, never as
     * an empty object.
     */
    default boolean applyImageAssetParseResult(long assetId, boolean success, String summary,
                                               String summaryJson, String errorMsg,
                                               String sourceType) {
        return applyImageAssetParseResult(assetId, null, success, summary, summaryJson,
                errorMsg, sourceType);
    }

    /**
     * Same booking door for the run that carries a generation token. The row
     * accepts a receipt only while no newer run has taken it (the token is
     * null on the row, or equals this one) and the row is not already booked,
     * so a single-picture rerun can safely replace an older attempt without
     * letting the older attempt answer last.
     *
     * @param parseToken generation token of the run that produced the receipt;
     *                   null keeps the legacy posture (any receipt may book
     *                   while the row is not done and no run owns it)
     */
    boolean applyImageAssetParseResult(long assetId, String parseToken, boolean success,
                                       String summary, String summaryJson, String errorMsg,
                                       String sourceType);

    /**
     * Booking door extended with the OCR text layer collected in the same
     * summary run. The layer is a side record: a receipt without it books the
     * summary exactly as before.
     */
    default boolean applyImageAssetParseResult(long assetId, boolean success, String summary,
                                               String summaryJson, String errorMsg,
                                               String sourceType, String ocrText,
                                               String ocrEngine, Integer ocrStatus,
                                               String ocrError) {
        return applyImageAssetParseResult(assetId, null, success, summary, summaryJson,
                errorMsg, sourceType, ocrText, ocrEngine, ocrStatus, ocrError);
    }

    /** Token-carrying spelling of the OCR-layer booking door. */
    default boolean applyImageAssetParseResult(long assetId, String parseToken, boolean success,
                                               String summary, String summaryJson, String errorMsg,
                                               String sourceType, String ocrText,
                                               String ocrEngine, Integer ocrStatus,
                                               String ocrError) {
        return applyImageAssetParseResult(assetId, parseToken, success, summary, summaryJson,
                errorMsg, sourceType);
    }

    /**
     * Internal original-view door of the image transcription chain: returns a
     * presigned GET url for the stored image bytes (ai-service worker read
     * side). Fail-closed on every shape that cannot serve bytes — a non-image
     * row (refusal names the actual file type), a row whose object key was
     * never persisted, and a key whose object is gone from the store all
     * refuse with the action the operator can take from the requirement
     * extraction page.
     */
    String grantImageOriginalViewUrl(long documentId);

    /**
     * Internal original-view door of the embedded-picture semantic leg:
     * presigned GET url over one {@code tp_document_image} row's stored
     * bytes (ai-service asset worker read side). Fail-closed — a missing
     * row (the id is named) and a row whose object never landed (the
     * re-upload action is named) both refuse with the operator entry point
     * instead of serving an empty url.
     */
    String grantImageAssetViewUrl(long assetId);

    /**
     * Re-submit door of the image transcription chain: a failed image
     * row re-enters parsing with a FRESH generation token and re-publishes
     * the dispatch message, so the dead run's write-back stays refused by the
     * generation gate. In-flight rows and non-image documents refuse with the
     * actual state named and the door the operator can use.
     */
    DocumentInfo requestImageReparse(long documentId);

    
    PageResult<DocumentInfo> list(long projectId, Integer status, String keyword, int page, int size);

    /**
 * Document list with server-side sorting : the sort pair is
 * resolved against the core column whitelist in SQL, so the whole project
 * window orders instead of the browser reshuffling one pageful. A null/blank
 * key keeps the historical id DESC default.
 *
 * @param sortBy whitelist key (id/name/file_type/size_bytes/chunk_count/
 * doc_category/status/file_hash); an off-list value is
 * refused with a human 400 naming the whitelist
 * @param sortDir asc for ascending, anything else (incl. null) = desc
 * @param category optional doc_category exact filter (document screening):
 * served server-side over the whole project window; a
 * blank/null value keeps all categories
 */
    PageResult<DocumentInfo> list(long projectId, Integer status, String keyword, String category,
                                  int page, int size, String sortBy, String sortDir);

/**
 * Document list narrowed to one document set: a non-null set id keeps only
 * rows whose set_id equals it inside the requested project (a foreign set id
 * matches nothing instead of leaking rows of another project); a null set id
 * is the historical unfiltered shape byte-for-byte.
 */
    PageResult<DocumentInfo> list(long projectId, Integer status, String keyword, String category,
                                  Long setId, int page, int size, String sortBy, String sortDir);

 
    /**
     * Deletes the document row and its derived parse artifacts. The knowledge
     * copies derived from this document always leave with it; requirement
     * points and cases derived from it survive unless the matching flag is on.
     */
    void delete(long operatorId, long id);

    /**
     * Deletes the document together with the caller-chosen derived assets.
     *
     * @param deleteRequirements also soft-delete the requirement points
     *                           derived from this document
     * @param deleteCases        also delete the test cases linked to those
     *                           requirement points (steps follow their case)
     */
    void delete(long operatorId, long id, boolean deleteRequirements, boolean deleteCases);

    /**
     * Counts what a delete of this document would take down (requirement
     * points, linked cases, knowledge ledger rows) so the confirmation dialog
     * can show the impact before the operator ticks the options.
     */
    com.sixbean.testpike.core.document.api.dto.DocumentDeletionImpact deletionImpact(long id);

    /**
 * Field-level category edit under the row optimistic lock ( package 2,
 * same posture as the plugin/tool edit doors): the caller must hand back
 * the revision it read; a stale token is refused with 40901 naming the
 * current version, a missing token with 40001. Category changes never
 * rewrite the usage switches as a side effect, and no downstream ingest
 * is re-triggered (DDL_DICT bridge stays upload-only per the ruling).
 *
 * @param operatorId audit operator
 * @param id document id (404 with a readable message when missing)
 * @param category target category (required; off-list values get a 400 naming the set)
 * @param revision expected row version (null=40001 -- the lock token is mandatory,
 * silent force-overwrite is refused)
 * @return the edited view (revision already bumped)
 */
    DocumentInfo updateCategory(long operatorId, long id, String category, Integer revision);

    /**
     * Per-document usage switches edit: all three switches must
     * be sent with their intended values (a missing field is refused with a
     * readable 40001 naming it -- no silent half-write), consumed under the
     * same optimistic lock as {@link #updateCategory}.
     *
     * @param operatorId       audit operator
     * @param id               document id (404 with a readable message when missing)
     * @param useForExtraction extraction participation (null=40001)
     * @param useInCasePrompt  case-prompt participation (null=40001)
     * @param useInGrounding   grounding participation (null=40001)
     * @param revision         expected row version (null=40001)
     * @return the edited view (revision already bumped)
     */
    DocumentInfo updateUsageSwitches(long operatorId, long id, Boolean useForExtraction,
                                     Boolean useInCasePrompt, Boolean useInGrounding,
                                     Integer revision);

    /**
 * Chunk text list (ai-service extraction input -- AiDocExtractMessage carries
 * only four fields without text, so chunks are pulled via the internal endpoint).
 */
    List<Map<String, Object>> chunks(long id);

    /**
 * Jump-to-source context door : the requested chunk
 * plus up to three preceding neighbours of the same document and the
 * chunk's 1-based position marker, so the extraction preview can explain a
 * thin chunk with its surrounding original text. Neighbour text obeys the
 * hot-updatable budget key {@code ai.doc.chunk-context-chars} — over
 * budget the farthest neighbours drop first. A foreign or stale chunk id
 * rejects honestly with zero writes.
 */
    com.sixbean.testpike.core.document.api.dto.ChunkContext chunkContext(
            long documentId, long chunkId);
}
