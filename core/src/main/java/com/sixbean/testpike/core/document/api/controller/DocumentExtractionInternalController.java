package com.sixbean.testpike.core.document.api.controller;

import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.document.api.dto.ConfirmExtractionResult;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.api.dto.ExtractRequest;
import com.sixbean.testpike.core.document.api.dto.ExtractionFailedRequest;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionEventRow;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import com.sixbean.testpike.core.document.api.dto.ExtractionResultWriteRequest;
import com.sixbean.testpike.core.document.domain.service.DocumentExtractionService;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


@RestController
@RequestMapping("/internal/documents")
public class DocumentExtractionInternalController {

    private final DocumentExtractionService documentExtractionService;
    private final com.sixbean.testpike.core.document.domain.service.DocumentService documentService;
    private final com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService documentImageLinkService;

    public DocumentExtractionInternalController(DocumentExtractionService documentExtractionService,
            com.sixbean.testpike.core.document.domain.service.DocumentService documentService,
            com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService documentImageLinkService) {
        this.documentExtractionService = documentExtractionService;
        this.documentService = documentService;
        this.documentImageLinkService = documentImageLinkService;
    }

    /**
     * Image transcription write-back (ai-service worker door). The row is
     * mutated only while it still parses under this generation token; a stale
     * or duplicate write-back is refused with a 409 naming the reason — an
     * old run can never overwrite a finished row.
     */
    @PostMapping("/{id}/parse-result")
    public Response<Boolean> parseResult(@PathVariable long id,
                                         @RequestBody com.sixbean.testpike.core.document.api.dto.ImageParseResultRequest request) {
        boolean applied = documentService.applyImageParseResult(
                id, request.parseToken(), request.success(),
                request.markdown(), request.errorMsg(), request.sourceType());
        if (!applied) {
            throw new com.sixbean.testpike.common.exception.ServiceException(
                    "该转录回执已过期（文档已处于终态或已重新提交新代次），本次结果未写入",
                    com.sixbean.testpike.common.exception.BizErrorCode.RESOURCE_CONFLICT);
        }
        return Response.builderSuccess(true);
    }

    /**
     * Embedded-picture asset write-back (ai-service worker door of the
     * semantic transcription leg). The asset row's own status is the guard:
     * a booked (done) row refuses a late receipt with a 409 naming the
     * reason, so a duplicate run never overwrites the summary that downstream
     * text-image matching already consumed.
     */
    @PostMapping("/images/{assetId}/parse-result")
    public Response<Boolean> imageAssetParseResult(
            @PathVariable long assetId,
            @RequestBody com.sixbean.testpike.core.document.api.dto.ImageAssetResultRequest request) {
        boolean applied = documentService.applyImageAssetParseResult(
                assetId, request.parseToken(), request.success(), request.summary(), request.summaryJson(),
                request.errorMsg(), request.sourceType(),
                request.ocrText(), request.ocrEngine(), request.ocrStatus(), request.ocrError());
        if (!applied) {
            throw new com.sixbean.testpike.common.exception.ServiceException(
                    "该内嵌图转录回执未被写入（资产行不存在，或已是完成终态不允许覆盖），本次结果未落库",
                    com.sixbean.testpike.common.exception.BizErrorCode.RESOURCE_CONFLICT);
        }
        return Response.builderSuccess(true);
    }

    /**
     * Original-view door of the image transcription chain (ai-service worker
     * read side): presigned GET url of the stored image bytes. Fail-closed —
     * non-image rows and rows without a stored original are refused with the
     * concrete reason and the operator entry point, never an empty url.
     */
    @GetMapping("/{id}/original-view-url")
    public Response<String> originalViewUrl(@PathVariable long id) {
        return Response.builderSuccess(documentService.grantImageOriginalViewUrl(id));
    }

    /**
     * Asset original-view door of the embedded-picture semantic leg
     * (ai-service asset worker read side): presigned GET url of one
     * harvested picture's stored bytes. Fail-closed exactly like the
     * document door — a missing row or missing object refuses naming the
     * concrete reason and the operator entry point, never an empty url.
     */
    @GetMapping("/images/{assetId}/view-url")
    public Response<String> assetViewUrl(@PathVariable long assetId) {
        return Response.builderSuccess(documentService.grantImageAssetViewUrl(assetId));
    }

    /**
     * Semantic matching read door (ai-service matching leg): transcribed
     * pictures of one document that own a summary but still have no
     * semantic candidate row, capped by the caller's batch size.
     */
    @GetMapping("/{documentId}/image-links/pending-targets")
    public Response<java.util.List<com.sixbean.testpike.core.document.api.dto.SemanticMatchTarget>> pendingImageMatchTargets(
            @PathVariable long documentId,
            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        return Response.builderSuccess(
                documentImageLinkService.pendingSemanticTargets(documentId, limit));
    }

    /**
     * Rescan candidate read door (ai-service semantic retry sweep): documents
     * with transcribed picture summaries that still own no semantic ledger
     * row while their chapter chunks are in place — pictures transcribed
     * before their chunks landed are re-matched from the ledger side, with
     * no call-site hook into the shared write-back door.
     */
    @GetMapping("/image-links/rescan-candidates")
    public Response<java.util.List<com.sixbean.testpike.core.document.api.dto.ImageMatchRescanCandidate>>
            imageMatchRescanCandidates(
                    @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return Response.builderSuccess(
                documentImageLinkService.listRescanCandidateDocs(limit));
    }

    /**
     * Rescan reporting door (ai-service sweep): books one attempt against
     * each listed picture so permanently refused pictures converge out of the
     * candidate set instead of re-spending an embedding every tick.
     */
    @PostMapping("/image-links/rescan-attempts")
    public Response<Boolean> recordImageRescanAttempts(@RequestBody java.util.List<Long> imageAssetIds) {
        documentImageLinkService.recordRescanAttempts(imageAssetIds);
        return Response.builderSuccess(Boolean.TRUE);
    }

    /** Failed-document variant: one attempt for every still-pending picture. */
    @PostMapping("/{documentId}/image-links/rescan-attempt-retry")
    public Response<Boolean> recordImageRescanRetryForPending(@PathVariable long documentId) {
        documentImageLinkService.recordRescanAttemptsForPending(documentId);
        return Response.builderSuccess(Boolean.TRUE);
    }

    /**
     * Semantic matching write door (ai-service matching leg): books one
     * picture's ranked chapter candidates as pending_confirm queue rows. The
     * confidence floor and the queue rules are decided inside the ledger, so
     * a below-floor candidate is refused there and counted, never silently
     * applied; a foreign asset id is refused naming the owning document.
     */
    @PostMapping("/{documentId}/image-links/semantic-candidates")
    public Response<com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt> bookImageSemanticCandidates(
            @PathVariable long documentId,
            @RequestBody com.sixbean.testpike.core.document.api.dto.SemanticCandidateBatchRequest request) {
        return Response.builderSuccess(documentImageLinkService.bookSemanticCandidates(
                documentId, request.imageAssetId(), request.candidates()));
    }

    /**
     * Cross-document semantic booking door (ai-service matching leg, picture
     * matched against another document's chapters): the ledger stratifies by
     * the hot-reload thresholds — direct link at the top band, the target
     * document's confirmation queue in the mid band, refused below the floor.
     * Scope (same set, else same project) and the feature switch are decided
     * inside the ledger door; this endpoint only transports evidence.
     */
    @PostMapping("/{documentId}/image-links/crossdoc-semantic-candidates")
    public Response<com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt> bookCrossDocumentImageCandidates(
            @PathVariable long documentId,
            @RequestBody com.sixbean.testpike.core.document.api.dto.SemanticCandidateBatchRequest request) {
        return Response.builderSuccess(documentImageLinkService.bookCrossDocumentCandidates(
                request.imageAssetId(), documentId, request.candidates()));
    }

    /**
     * Outbound linked-picture counter (joint-fold exclusion door for the
     * extraction service): how many of this document's own pictures are
     * currently 'linked' into other documents' chapters. Pure read of the
     * ledger state; the exclusion decision lives with the caller.
     */
    @GetMapping("/{documentId}/image-links/crossdoc-outbound-count")
    public Response<Long> countOutboundCrossDocImageLinks(@PathVariable long documentId) {
        return Response.builderSuccess(documentImageLinkService.countOutboundCrossDocLinks(documentId));
    }

    /**
     * Confirmation queue read door (admin bridge for the picture-text
     * confirmation page): one page of ledger rows of this document filtered
     * by confirmation state (default pending_confirm), both sides of every
     * pair inline so one page load is enough to decide.
     */
    @GetMapping("/{documentId}/image-links/queue")
    public Response<com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage> imageLinkQueue(
            @PathVariable long documentId,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return Response.builderSuccess(
                documentImageLinkService.queuePage(documentId, status, page, size));
    }

    /**
     * One-click confirm door: the pending pair of this document takes effect
     * as linked. A foreign or already-decided row is refused naming ids and
     * the current state — the ledger decides, this door only forwards.
     */
    @PostMapping("/{documentId}/image-links/{linkId}/confirm")
    public Response<com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage> confirmImageLink(
            @PathVariable long documentId, @PathVariable long linkId) {
        documentImageLinkService.confirm(documentId, linkId);
        return Response.builderSuccess(null);
    }

    /** One-click refuse door: the pending pair stays out of the ledger effect. */
    @PostMapping("/{documentId}/image-links/{linkId}/reject")
    public Response<com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage> rejectImageLink(
            @PathVariable long documentId, @PathVariable long linkId) {
        documentImageLinkService.reject(documentId, linkId);
        return Response.builderSuccess(null);
    }

    /**
     * Archived OCR text read of one queue row (admin bridge back of the
     * comparison window's text tab): returns what the engine actually read off
     * the picture, or the archived failure with its named reason. The row's
     * document ownership lives in the ledger — a foreign row is refused there.
     */
    @GetMapping("/{documentId}/image-links/{linkId}/ocr-text")
    public Response<com.sixbean.testpike.core.document.api.dto.ImageLinkOcrText> imageLinkOcrText(
            @PathVariable long documentId, @PathVariable long linkId) {
        return Response.builderSuccess(documentImageLinkService.ocrTextForLink(documentId, linkId));
    }

    /**
     * Original-picture read of one queue row (admin bridge back of the clicked
     * picture name): the reviewer checks the very picture behind a picture name
     * before answering. The row's document ownership and the signing channel
     * are decided inside the ledger; a foreign, purged or object-less row comes
     * back as a readable refusal, never an empty url.
     */
    @GetMapping("/{documentId}/image-links/{linkId}/view-url")
    public Response<String> imageLinkViewUrl(@PathVariable long documentId, @PathVariable long linkId) {
        return Response.builderSuccess(documentImageLinkService.viewUrlForLink(documentId, linkId));
    }

    @PostMapping("/{documentId}/image-links/{linkId}/retranscribe")
    public Response<com.sixbean.testpike.core.document.api.dto.ImageAssetRerunReceipt> retranscribeImageLink(
            @PathVariable long documentId, @PathVariable long linkId) {
        return Response.builderSuccess(documentImageLinkService.retranscribe(
                documentId, linkId, OperatorContext.currentOperatorId()));
    }

    /**
     * Reviewer supplement write door of one queue row: the model summary card is
     * structural and length-capped, so the reviewer records the evidence it lost
     * against the very picture they looked at. The text lands on the asset row
     * and is merged into every downstream digest; a blank text clears it. A row
     * of another document is refused inside the ledger.
     */
    @PutMapping("/{documentId}/image-links/{linkId}/supplement")
    public Response<String> saveImageLinkSupplement(@PathVariable long documentId,
                                                    @PathVariable long linkId,
                                                    @RequestBody com.sixbean.testpike.core.document.api.dto.ImageLinkSupplementRequest request) {
        return Response.builderSuccess(documentImageLinkService.saveSummarySupplement(
                documentId, linkId, request == null ? null : request.supplement(),
                OperatorContext.currentOperatorId()));
    }

    /** Submit extraction (body {modelHint?, preempt?}; 409 human message while
     *  running; retry idempotency = confirmed items never duplicate). */
    @PostMapping("/{id}/extract")
    public Response<DocumentInfo> extract(@PathVariable long id,
                                          @RequestBody(required = false) ExtractRequest request) {
        String modelHint = request == null ? null : request.modelHint();
        String dimensionHint = request == null ? null : request.dimensionHint();
        boolean preempt = request != null && request.preempt();
        return Response.builderSuccess(documentExtractionService.extract(
                OperatorContext.currentOperatorId(), id, modelHint, dimensionHint, preempt,
                request == null ? null : request.chunkIds()));
    }

    /**
 * ④: current extraction-generation token (ai-service generation
 * self-check read endpoint). The token is internal generation-reconciliation
 * data, never a user-facing display value; same token = keep running,
 * foreign token = this superseded run aborts itself.
 */
    @GetMapping("/{id}/extract-token")
    public Response<String> extractToken(@PathVariable long id) {
        return Response.builderSuccess(documentExtractionService.currentExtractToken(id));
    }

    
    @GetMapping("/{id}/extraction")
    public Response<ExtractionPreview> extraction(@PathVariable long id,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return Response.builderSuccess(documentExtractionService.extraction(id, page, size));
    }

    /** cursor window of the live run's process events
 * (cursor = last row id the viewer saw; an absent limit falls back to the
 * hot key ai.stream.chunk-size, clamped 10~1000). Read-only observation
 * face — the project-ownership gate sits on the admin controller. */
    /**
 * Run-history revisit door (R67): per-run rows of this document's extraction
 * process ledger, newest run first (absent limit falls back to the hot key
 * window). Read-only observation face — the project-ownership gate sits on
 * the admin controller, same posture as the extraction-events door below.
 */
    @GetMapping("/{id}/extraction-runs")
    public Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>>
            extractionRuns(@PathVariable long id,
                           @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(documentExtractionService.extractionRuns(id, limit));
    }

    @GetMapping("/{id}/extraction-events")
    public Response<List<ExtractionEventRow>> extractionEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        return Response.builderSuccess(
                documentExtractionService.extractionEvents(id, cursor, limit, runToken));
    }

    /**
 * segment C1 (R62): cursor window of the newest channel-B spec
 * extraction attempt for this document (cursor = last row id the viewer
 * saw; absent limit falls back to the hot key ai.stream.chunk-size).
 * Read-only observation face — the project-ownership gate sits on the
 * admin controller, same posture as the extraction-events door above.
 */
    @GetMapping("/{id}/spec-extraction-events")
    public Response<List<ExtractionEventRow>> specExtractionEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        return Response.builderSuccess(
                documentExtractionService.specExtractionEvents(id, cursor, limit, runToken));
    }

    /**
 * Per-run revisit door of the channel-B spec extraction process ledger
 * (R67): aggregated run rows newest first, same shared shape as the
 * requirement-extraction history door above. Read-only observation face —
 * the project-ownership gate sits on the admin controller.
 */
    @GetMapping("/{id}/spec-extraction-runs")
    public Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>>
            specExtractionRuns(@PathVariable long id,
                               @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(
                documentExtractionService.specExtractionRuns(id, limit));
    }

    /**
 * Tail window of the newest image-document transcription attempt
 * (R62/R67): cursor = last row id the viewer saw; an absent limit falls
 * back to the shared hot key. Read-only observation face — the project
 * ownership gate sits on the admin controller, same posture as the doors
 * above.
 */
    @GetMapping("/{id}/image-parse-events")
    public Response<List<ExtractionEventRow>> imageParseEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        return Response.builderSuccess(
                documentExtractionService.imageParseEvents(id, cursor, limit, runToken));
    }

    /**
 * Per-run revisit door of the image transcription process ledger (R67):
 * aggregated run rows newest first, shared shape, honest empty list for
 * documents that never transcribed.
 */
    @GetMapping("/{id}/image-parse-runs")
    public Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>>
            imageParseRuns(@PathVariable long id,
                           @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(
                documentExtractionService.imageParseRuns(id, limit));
    }

    /** Adoption door body: chosen face of a booked conflict card. */
    @PostMapping("/{id}/extraction/resolve-conflict")
    public Response<Void> resolveExtractionConflict(
            @PathVariable long id,
            @RequestBody com.sixbean.testpike.core.document.api.dto.ResolveConflictBody request) {
        documentExtractionService.resolveExtractionConflict(
                id, request.cardTitle(), request.chosenDocumentId());
        return Response.builderSuccess(null);
    }

    /** Tri-state confirm (body {items[], dispositions?}; dispositions = preview item id -> KEEP_AS_IS/FORCE_NEW). */
    @PostMapping("/{id}/confirm-extraction")
    public Response<ConfirmExtractionResult> confirmExtraction(
            @PathVariable long id, @RequestBody ConfirmExtractionBody request) {
        return Response.builderSuccess(documentExtractionService.confirmExtraction(
                OperatorContext.currentOperatorId(), id, request.items(), request.dispositions()));
    }

    /**
     * Full-store confirm (no body): the server lands every item of the
     * current extraction preview in one transaction, so pagination in the
     * viewer can never cap the result. Same gates as the checkbox door.
     */
    @PostMapping("/{id}/confirm-all-extraction")
    public Response<ConfirmExtractionResult> confirmAllExtraction(@PathVariable long id) {
        return Response.builderSuccess(documentExtractionService.confirmAllExtraction(
                OperatorContext.currentOperatorId(), id));
    }

    /** Confirm-door request body (the writeback record stays untouched on purpose). */
    public record ConfirmExtractionBody(List<ExtractionItem> items,
                                        Map<Long, String> dispositions) {
    }

    /**
 * ③: explicit cancel of a running extraction (rotates the
 * generation, settles the row to 1 with the human cancel reason; honest
 * rejection when nothing is extracting).
 */
    @PostMapping("/{id}/extraction-cancel")
    public Response<DocumentInfo> cancelExtraction(@PathVariable long id) {
        return Response.builderSuccess(documentExtractionService.cancelExtraction(
                OperatorContext.currentOperatorId(), id));
    }

    
    @PostMapping("/{id}/extraction-result")
    public Response<Void> writeExtractionResult(@PathVariable long id,
                                                @RequestBody ExtractionResultWriteRequest request) {
        documentExtractionService.writeExtractionResult(id, request.items(), request.extractToken());
        return Response.builderSuccess(null);
    }

    
    @PostMapping("/{id}/extraction-failed")
    public Response<Void> markExtractionFailed(@PathVariable long id,
                                               @RequestBody ExtractionFailedRequest request) {
        documentExtractionService.markExtractionFailed(id, request.errorMsg(), request.extractToken());
        return Response.builderSuccess(null);
    }
}
