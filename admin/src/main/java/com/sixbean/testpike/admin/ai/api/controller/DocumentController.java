package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.common.storage.Upload;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import com.sixbean.testpike.common.storage.UploadChannel;

import com.sixbean.testpike.admin.ai.api.dto.ChunkContextView;
import com.sixbean.testpike.admin.ai.api.dto.ConfirmExtractionRequest;
import com.sixbean.testpike.admin.ai.api.dto.ResolveExtractionConflictRequest;
import com.sixbean.testpike.admin.ai.api.dto.ConfirmExtractionResultView;
import com.sixbean.testpike.admin.ai.api.dto.ExtractionEventView;
import java.util.ArrayList;
import java.util.List;
import com.sixbean.testpike.admin.ai.api.dto.DocumentBatchFailureView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentBatchUploadView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentCategoryRequest;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentUsageSwitchesRequest;
import com.sixbean.testpike.admin.ai.api.dto.ExtractRequest;
import com.sixbean.testpike.admin.ai.api.dto.ExtractionPreviewView;
import com.sixbean.testpike.admin.ai.api.dto.ImageAssetRerunReceiptView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkOcrTextView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkQueueView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkSupplementRequest;
import com.sixbean.testpike.admin.ai.app.service.ExtractionEventStreamBridge;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocumentClient;
import com.sixbean.testpike.admin.aichat.app.component.SseFrameWriter;
import com.sixbean.testpike.admin.aichat.app.component.SseWindowSettings;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.auth.infrastructure.remote.client.ConfigValueClient;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;


@RestController
@RequestMapping("/api/v1/ai/documents")
public class DocumentController {

    private final CoreDocumentClient coreDocumentClient;
    private final ProjectAccessGuard guard;
    private final ExtractionEventStreamBridge eventStreamBridge;
    private final SseWindowSettings sseWindow;
    private final ConfigValueClient configValueClient;

    /** Hot-updatable per-request batch ceiling (tp_sys_config seed, system group). */
    private static final String BATCH_MAX_FILES_KEY = "upload.batch.max-files";
    private static final int DEFAULT_BATCH_MAX_FILES = 50;

    public DocumentController(CoreDocumentClient coreDocumentClient, ProjectAccessGuard guard,
                              ExtractionEventStreamBridge eventStreamBridge,
                              SseWindowSettings sseWindow, ConfigValueClient configValueClient) {
        this.coreDocumentClient = coreDocumentClient;
        this.guard = guard;
        this.eventStreamBridge = eventStreamBridge;
        this.sseWindow = sseWindow;
        this.configValueClient = configValueClient;
    }

    /**
 * The optional sort pair forwards to the core column whitelist (single gate). */
    @GetMapping
    public Response<PageView<DocumentInfoView>> list(@RequestParam long projectId,
                                                     @RequestParam(required = false) Integer status,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String category,
                                                     @RequestParam(required = false) Long setId,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int size,
                                                     @RequestParam(required = false) String sortBy,
                                                     @RequestParam(required = false) String sortDir) {
        CurrentUser user = UserContext.current();
        guard.assertCanView(user, projectId);
        return Response.builderSuccess(
                coreDocumentClient.list(projectId, status, keyword, category, setId, page, size, sortBy, sortDir));
    }

    
    @Upload(UploadChannel.DOC_CHAIN)
    @PostMapping
    public Response<DocumentInfoView> upload(@RequestParam long projectId,
                                             @RequestParam(required = false) String category,
                                             @RequestParam(required = false) Long setId,
                                             @RequestPart("file") MultipartFile file) throws IOException {
        CurrentUser user = UserContext.current();
        guard.assertCanWriteRequirement(user, projectId);
        return Response.builderSuccess(coreDocumentClient.upload(projectId,
                file.getBytes(), file.getOriginalFilename(), category, setId));
    }

    /**
     * Batch upload door (POST /api/v1/ai/documents/batch): one write check for
     * the whole batch, then the verified single-file pipeline runs per file so
     * no second validation ladder exists (one verdict source). A rejected file
     * never voids its siblings — each failure is itemised as
     * {index, fileName, reason, messageKey, params} for a per-file retry.
     * Empty batches and counts above the hot upload.batch.max-files ceiling
     * reject the request upfront and name the ceiling and the carried count.
     */
    @Upload(UploadChannel.DOC_CHAIN)
    @PostMapping("/batch")
    public Response<DocumentBatchUploadView> uploadBatch(@RequestParam long projectId,
                                                         @RequestParam(required = false) String category,
                                                         @RequestParam(required = false) Long setId,
                                                         @RequestPart("files") MultipartFile[] files) {
        CurrentUser user = UserContext.current();
        guard.assertCanWriteRequirement(user, projectId);
        int max = batchMaxFiles();
        if (files == null || files.length == 0) {
            throw new ServiceException("Batch upload received no files: pick at least one file "
                    + "in the upload dialog and submit again.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("upload.batch.empty");
        }
        if (files.length > max) {
            throw new ServiceException("Batch upload carries " + files.length + " files, above the "
                    + "upload.batch.max-files ceiling (" + max + "); use smaller batches or adjust "
                    + "upload.batch.max-files in System Settings -> Config Center.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("upload.batch.tooManyFiles", max, files.length);
        }
        List<DocumentInfoView> accepted = new ArrayList<>();
        List<DocumentBatchFailureView> failures = new ArrayList<>();
        for (int i = 0; i < files.length; i++) {
            MultipartFile file = files[i];
            String name = file.getOriginalFilename();
            try {
                accepted.add(coreDocumentClient.upload(projectId, file.getBytes(), name, category, setId));
            } catch (ServiceException rejected) {
                failures.add(new DocumentBatchFailureView(i + 1, name,
                        rejected.getMessage(), rejected.getMessageKey(), rejected.getParams()));
            } catch (IOException | RuntimeException unreadable) {
                failures.add(new DocumentBatchFailureView(i + 1, name,
                        "The file could not be read or the storage channel failed: "
                                + unreadable.getMessage(), null, null));
            }
        }
        return Response.builderSuccess(new DocumentBatchUploadView(
                files.length, accepted.size(), failures.size(), accepted, failures));
    }

    /**
     * Reads the batch ceiling hot per request; a blank, non-numeric or
     * non-positive stored value falls back to the shipped default so a typo
     * in the config table can never wedge uploads shut.
     */
    private int batchMaxFiles() {
        String raw = configValueClient.getValue(BATCH_MAX_FILES_KEY, String.valueOf(DEFAULT_BATCH_MAX_FILES));
        try {
            int parsed = Integer.parseInt(raw == null ? "" : raw.trim());
            return parsed > 0 ? parsed : DEFAULT_BATCH_MAX_FILES;
        } catch (RuntimeException invalidValue) {
            return DEFAULT_BATCH_MAX_FILES;
        }
    }

    
    @GetMapping("/{id}")
    public Response<DocumentInfoView> get(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(doc);
    }

 
    @DeleteMapping("/{id}")
    public Response<Void> delete(@PathVariable long id,
                                 @RequestParam(required = false) Boolean deleteRequirements,
                                 @RequestParam(required = false) Boolean deleteCases) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        coreDocumentClient.delete(id,
                Boolean.TRUE.equals(deleteRequirements), Boolean.TRUE.equals(deleteCases));
        return Response.builderSuccess(null);
    }

    /** Impact preview for the delete confirmation dialog: derived requirement points, linked cases, knowledge copies. */
    @GetMapping("/{id}/deletion-impact")
    public Response<com.sixbean.testpike.admin.ai.api.dto.DocumentDeletionImpactView> deletionImpact(
            @PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.deletionImpact(id));
    }

    /**
     * Field-level category edit (PATCH /ai/documents/{id}/category): write
     * door = same requirement-input surface as upload/delete; the caller's
     * revision is consumed by core (stale=40901 naming the current version,
     * missing=40001). get-first keeps the 404 human-readable message ahead.
     */
    @PatchMapping("/{id}/category")
    public Response<DocumentInfoView> updateCategory(@PathVariable long id,
                                                     @RequestBody DocumentCategoryRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.updateCategory(id, request));
    }

    /** Per-document usage switches edit (PATCH /ai/documents/{id}/usage-switches). */
    @PatchMapping("/{id}/usage-switches")
    public Response<DocumentInfoView> updateUsageSwitches(
            @PathVariable long id, @RequestBody DocumentUsageSwitchesRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.updateUsageSwitches(id, request));
    }

 
    @PostMapping("/{id}/extract")
    public Response<DocumentInfoView> extract(@PathVariable long id,
                                              @RequestBody(required = false) ExtractRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.extract(id,
                request == null ? new ExtractRequest(null) : request));
    }

    /**
     * Re-parse door for failed image documents: core rotates the generation
     * token and re-dispatches the transcription task; in-flight rows and text
     * documents come back as honest refusals naming the real state. Write
     * door = same surface as upload/extract.
     */
    @PostMapping("/{id}/reparse")
    public Response<DocumentInfoView> reparse(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.reparseImage(id));
    }

    /**
     * Explicit cancel of a running extraction (self-recovery lane): core rotates the
     * generation token, settles the row back to parsed(1) with the cancel reason and the
     * in-flight run self-aborts at its next seam. Write door = same surface as
     * upload/extract; "nothing is extracting" comes back as core's honest 409.
     */
    @PostMapping("/{id}/extraction-cancel")
    public Response<DocumentInfoView> cancelExtraction(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.cancelExtraction(id));
    }

    
    @GetMapping("/{id}/extraction")
    public Response<ExtractionPreviewView> extraction(@PathVariable long id,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.extraction(id, page, size));
    }

    /** Cursor window of the extraction's process events tail-f
 * observation face, read-only; ownership gate = assertCanView, same as
 * the preview read; an absent limit defers to the core hot key). */
    @GetMapping("/{id}/extraction-events")
    public Response<List<ExtractionEventView>> extractionEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.extractionEvents(id, cursor, limit, runToken));
    }

    /**
 * Per-run revisit door of the extraction process tail (R67): lets the
 * preview dialog tell "frames aged out of retention" apart from "this run
 * produced nothing"; read-only, ownership gate = assertCanView like the
 * extraction-events door above.
 */
    @GetMapping("/{id}/extraction-runs")
    public Response<List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView>> extractionRuns(
            @PathVariable long id,
            @RequestParam(required = false) Integer limit) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.extractionRuns(id, limit));
    }

    /**
 * Cursor window of the newest channel-B spec-extraction attempt's
 * process events : read-only tail for the import
 * wizard's sub-window; ownership gate = assertCanView, same as the
 * preview read; an absent limit defers to the core hot key.
 */
    @GetMapping("/{id}/spec-extraction-events")
    public Response<List<ExtractionEventView>> specExtractionEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.specExtractionEvents(id, cursor, limit, runToken));
    }

    /**
 * Per-run revisit door of the spec extraction process tail (R67): the
 * import list's row-level entry reads these rows so the history outlives
 * the wizard; read-only, ownership gate = assertCanView like the doors
 * above.
 */
    @GetMapping("/{id}/spec-extraction-runs")
    public Response<List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView>> specExtractionRuns(
            @PathVariable long id,
            @RequestParam(required = false) Integer limit) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.specExtractionRuns(id, limit));
    }

    /**
 * Tail window of the newest image-document transcription attempt:
 * read-only process view for the document list's parse-detail door;
 * ownership gate = assertCanView, same posture as the spec tail above.
 */
    @GetMapping("/{id}/image-parse-events")
    public Response<List<ExtractionEventView>> imageParseEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String runToken) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.imageParseEvents(id, cursor, limit, runToken));
    }

    /**
 * Per-run revisit door of the image transcription process ledger (R67):
 * row-level history so the tail outlives the drawer; read-only, ownership
 * gate = assertCanView like the doors above.
 */
    @GetMapping("/{id}/image-parse-runs")
    public Response<List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView>> imageParseRuns(
            @PathVariable long id,
            @RequestParam(required = false) Integer limit) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.imageParseRuns(id, limit));
    }

    /**
 * Live tail of the extraction's process events : one SSE
 * stream per open drawer, frames ride in strictly increasing cursor order
 * and the stream seals when the document settles. EventSource cannot carry
 * the login token, so the browser consumes this with fetch + ReadableStream
 * exactly like the dialog stream door; when the wire drops, the viewer
 * degrades to the plain cursor window above (poll fallback) and reopens
 * from the last cursor it saw — nothing is skipped, nothing replays.
 */
    @GetMapping("/{id}/extraction-events/stream")
    public SseEmitter extractionEventStream(@PathVariable long id,
                                            @RequestParam(defaultValue = "0") long cursor,
                                            HttpServletResponse response) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        // Proxy buffering would batch the frames and recreate the dead-spinner
        // failure the tail exists to prevent (same header pair as the dialog door).
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        SseEmitter emitter = sseWindow.openEmitter();
        SseFrameWriter writer = new SseFrameWriter(emitter, response);
        // Virtual thread per drawer: the pump blocks on cursor polls, which is
        // exactly what virtual threads are for.
        Thread.ofVirtual().name("doc-extract-tail-" + id).start(LocaleThreadScope.wrapCurrentLocale(() -> {
            try {
                eventStreamBridge.stream(id, cursor, writer);
            } catch (RuntimeException pumpDied) {
                writer.write("error", cursor + 1,
                        "The extraction event channel is temporarily unavailable: " + pumpDied.getMessage(), null);
                writer.complete();
            }
        }));
        return emitter;
    }

    /**
 * WR batch segment C: jump-to-source context door for the extraction
 * preview (requested chunk verbatim + preceding neighbours + position
 * marker), so a thin chunk can be read inside its surrounding original
 * text. Read gate = project member assertCanView (same order as the detail
 * endpoint). Ownership of the chunk id is enforced single-sourced by core —
 * a foreign or stale id arrives as a found=false answer carrying no text
 * (never another document's content), so the door stays an honest 200.
 */
    @GetMapping("/{id}/chunks/{chunkId}")
    public Response<ChunkContextView> chunk(@PathVariable long id, @PathVariable long chunkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.chunkContext(id, chunkId));
    }

    
    @PostMapping("/{id}/confirm-extraction")
    public Response<ConfirmExtractionResultView> confirmExtraction(
            @PathVariable long id, @RequestBody ConfirmExtractionRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.confirmExtraction(id, request));
    }

    /** Adoption door for one booked conflict card: write gate is the very same
     * surface as the confirm doors, so no permission widens here. The chosen
     * document's expression lands verbatim on the requirement and the card
     * stays in the preview marked adopted; core answers unknown titles and
     * foreign document ids with the offending value named. */
    @PostMapping("/{id}/extraction/resolve-conflict")
    public Response<Void> resolveExtractionConflict(
            @PathVariable long id, @RequestBody ResolveExtractionConflictRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        coreDocumentClient.resolveExtractionConflict(id, request);
        return Response.builderSuccess(null);
    }

    /** Full-store confirm door : every preview item lands in one core
 * transaction regardless of how the viewer pages; write gate is the very
 * same surface as the checkbox door, so no permission widens here. */
    @PostMapping("/{id}/confirm-all-extraction")
    public Response<ConfirmExtractionResultView> confirmAllExtraction(@PathVariable long id) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.confirmAllExtraction(id));
    }

    /**
     * Picture-text confirmation queue read (GET /{id}/image-links/queue): one
     * page of candidate links of this document with both sides inline, so the
     * operator answers a row with one click. Gate = the document detail's view
     * door; ordering, page clamping and the unknown-status refusal (naming the
     * rejected value) all live in the core ledger, never re-implemented here.
     */
    @GetMapping("/{id}/image-links/queue")
    public Response<ImageLinkQueueView> imageLinkQueue(@PathVariable long id,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.imageLinkQueue(id, status, page, size));
    }

    /** One-click confirm door: the pending pair takes effect as linked. */
    @PostMapping("/{id}/image-links/{linkId}/confirm")
    public Response<Void> confirmImageLink(@PathVariable long id, @PathVariable long linkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        coreDocumentClient.confirmImageLink(id, linkId);
        return Response.builderSuccess(null);
    }

    /** One-click refuse door: the pending pair stays out of the evidence set. */
    @PostMapping("/{id}/image-links/{linkId}/reject")
    public Response<Void> rejectImageLink(@PathVariable long id, @PathVariable long linkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        coreDocumentClient.rejectImageLink(id, linkId);
        return Response.builderSuccess(null);
    }

    /**
     * Original-picture read of one queue row (GET /{id}/image-links/{linkId}/view-url):
     * the clicked picture name answers a short-lived signed GET url so the reviewer
     * sees the very picture before answering. Gate = the queue read's view door; the
     * row's document ownership and the signing channel are decided in the core ledger.
     */
    @GetMapping("/{id}/image-links/{linkId}/view-url")
    public Response<String> imageLinkViewUrl(@PathVariable long id, @PathVariable long linkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.imageLinkViewUrl(id, linkId));
    }

    /**
     * Reviewer supplement write of one queue row (PUT /{id}/image-links/{linkId}/supplement):
     * the model summary card is structural and capped, so the reviewer records what
     * it lost. Same write gate as the one-click verdict; a blank text clears it.
     */
    @PutMapping("/{id}/image-links/{linkId}/supplement")
    public Response<String> saveImageLinkSupplement(@PathVariable long id, @PathVariable long linkId,
                                                    @RequestBody ImageLinkSupplementRequest request) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.saveImageLinkSupplement(
                id, linkId, request == null ? null : request.supplement()));
    }

    /**
     * Archived OCR text of one queue row (GET /{id}/image-links/{linkId}/ocr-text):
     * the comparison window's text tab asks for the one row under review, so the
     * reviewer sees what the engine actually read off the picture instead of only
     * the model summary. Gate = the queue read's view door; a row that was never
     * archived, a failed read and a foreign row are all decided in the core
     * ledger and surface here verbatim.
     */
    @GetMapping("/{id}/image-links/{linkId}/ocr-text")
    public Response<ImageLinkOcrTextView> imageLinkOcrText(@PathVariable long id,
                                                           @PathVariable long linkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanView(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.imageLinkOcrText(id, linkId));
    }

    /**
     * Single-picture rerun of one queue row (POST /{id}/image-links/{linkId}/retranscribe):
     * regenerates the summary of exactly this picture and leaves the rest of the
     * document untouched. Same write gate as upload; whether the row may start
     * again (only a settled picture starts, a second click while one run is in
     * flight is refused by name) is decided in the core ledger, and the receipt
     * names the run so the row can show its in-progress state.
     */
    @PostMapping("/{id}/image-links/{linkId}/retranscribe")
    public Response<ImageAssetRerunReceiptView> retranscribeImageLink(@PathVariable long id,
                                                                     @PathVariable long linkId) {
        CurrentUser user = UserContext.current();
        DocumentInfoView doc = coreDocumentClient.get(id);
        guard.assertCanWriteRequirement(user, doc.projectId());
        return Response.builderSuccess(coreDocumentClient.rerunImageLinkTranscription(id, linkId));
    }
}
