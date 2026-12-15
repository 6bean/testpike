package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import com.sixbean.testpike.core.document.api.dto.ImageAssetRerunReceipt;
import com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt;
import com.sixbean.testpike.core.document.api.dto.SemanticCandidateItem;
import com.sixbean.testpike.core.document.api.dto.SemanticMatchTarget;

import java.util.List;

/**
 * Picture-text matching ledger: which embedded picture illustrates which text
 * chapter, per evidence channel, with confirmation state.
 * <p>Two channels, one ledger (tp_document_image_link):
 * <ul>
 * <li>anchor — structural evidence: the picture's body-flow heading equals a
 * chunk's chapter, so the link takes effect directly (confidence 1.0, status
 * linked) without any LLM cost or human step;</li>
 * <li>semantic — retrieval evidence from the transcription summary against
 * chapter text: candidates above the hot floor wait in the queue as
 * pending_confirm and only take effect through one human click; below-floor
 * candidates are refused at the door and never booked.</li>
 * </ul>
 * A wrong picture attached silently is worse than no picture, so the floor
 * guards the ledger and the queue guards the click.
 */
public interface DocumentImageLinkService {

    /**
     * Books anchor-channel links for one document: every transcribed picture
     * with an anchor heading that exactly matches a chunk chapter gets a
     * high-confidence linked row. Idempotent — assets that already have an
     * anchor row are skipped.
     *
     * @param documentId owning document
     * @return number of newly booked link rows
     */
    int linkAnchoredForDocument(long documentId);

    /**
     * Books (or refreshes) a semantic-channel candidate row as pending_confirm.
     * A candidate whose confidence falls below the hot-config floor is refused
     * at the door without a ledger write.
     *
     * @param imageId    asset row id (tp_document_image)
     * @param chunkId    text chunk id (tp_document_chunk) of the same document
     * @param confidence 0..1 retrieval similarity
     * @return the ledger row id, or -1 when the floor refused the candidate
     */
    long bookSemanticCandidate(long imageId, long chunkId, double confidence);

    /**
     * Books a whole candidate batch handed in by the retrieval leg in one
     * receipt, so the leg learns exactly what the ledger did (newly queued /
     * already queued / refused by the confidence floor / refused as foreign)
     * instead of guessing from a boolean. One poisoned pair never aborts the
     * rest of the batch.
     *
     * @param documentId    owning document of every pair in the batch
     * @param imageAssetId  asset row the candidates describe
     * @param candidates    retrieval candidates (chunk id + 0..1 similarity)
     * @return per-outcome counts of this batch
     */
    SemanticBookingReceipt bookSemanticCandidates(long documentId, long imageAssetId,
                                                  List<SemanticCandidateItem> candidates);

    /**
     * Cross-document booking door: books semantic candidates found for one
     * transcribed picture against another document's chapters inside the same
     * project (document sets first, same-project documents otherwise). The
     * ledger stratifies by confidence: at or above the direct threshold the
     * row links without a human step, between the queue floor and the
     * threshold it waits in the target document's confirmation queue, below
     * the floor nothing is booked. A pair whose picture already lives in the
     * named target document delegates to the single-document door so the
     * existing queue-only semantics stay untouched.
     *
     * @param imageAssetId    the transcribed picture asset
     * @param targetDocumentId the document whose chapters were matched
     * @param candidates      ranked (chunkId, confidence) pairs
     * @return per-outcome counts of this batch
     */
    SemanticBookingReceipt bookCrossDocumentCandidates(long imageAssetId, long targetDocumentId,
                                                       List<SemanticCandidateItem> candidates);

    /**
     * Read side of the semantic leg: transcribed pictures of one document that
     * already own a summary but still have no semantic candidate row. Ordered
     * by harvest sequence, capped by the caller.
     */
    List<SemanticMatchTarget> pendingSemanticTargets(long documentId, int limit);

    /**
     * Rescan queue read side: documents whose transcribed summaries still
     * have no semantic candidate row while their chapter chunks already
     * exist — the retry surface for pictures transcribed before the chunks
     * landed. Discovery is a query over the ledger, never a call-site hook.
     * Ordered by document id, capped by the caller; a non-positive cap reads
     * as an honest empty list, never a whole-ledger scan.
     */
    java.util.List<com.sixbean.testpike.core.document.api.dto.ImageMatchRescanCandidate>
            listRescanCandidateDocs(int limit);

    /**
     * Rescan reporting door: one sweep attempt per listed picture. Pictures
     * reach doc.image.rescan-attempt-cap attempts and leave both rescan read
     * doors, so a permanently below-floor picture stops re-spending one
     * embedding every tick; raising the hot key admits it again.
     */
    void recordRescanAttempts(java.util.List<Long> imageAssetIds);

    /**
     * Failed-document variant of the reporting door: one attempt for every
     * still-pending picture of the document (the leg failed before
     * per-picture accounting was possible).
     */
    void recordRescanAttemptsForPending(long documentId);

    /**
     * Paged read side of the confirmation queue page: ledger rows of one
     * document filtered by confirmation state (null/blank = pending_confirm),
     * highest confidence first, each row carrying both sides of the pair so
     * one page load is enough to decide. A page number below 1 is treated as
     * the first page and size is clamped to 1..200 so a hostile query string
     * never scans the whole ledger; an unknown status value is refused
     * naming the value and the usable choices.
     */
    com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage queuePage(
            long documentId, String status, int page, int size);

    /**
     * Archived OCR text of one queue row's picture, read on demand by the
     * comparison window: the reviewer checks what the engine actually read off
     * the picture against the generated summary. The queue list only carries
     * the archive state and a character count — a picture's plain text is far
     * too long to serve inline for every row. A row whose text was never
     * archived is refused naming the switch and the re-run entry instead of
     * pretending an empty text; an archived failure (status 2/3) is returned
     * as an honest state with its named reason.
     */
    com.sixbean.testpike.core.document.api.dto.ImageLinkOcrText ocrTextForLink(
            long documentId, long linkId);

    /**
     * Human click: pending_confirm takes effect as linked. Only a
     * pending_confirm row of this document can be confirmed; a foreign or
     * already-decided row is refused naming the offending ids.
     */
    void confirm(long documentId, long linkId);

    /**
     * Original-picture door of one ledger row: the reviewer looks at the
     * picture itself before answering, so a picture name in the queue must
     * open the stored bytes without leaving the page. The row's document
     * ownership is checked first (a foreign or purged row is refused naming
     * the offending ids), then the picture is signed through the single
     * asset-view channel — never a second URL scheme.
     *
     * @param documentId owning document of the queue under review
     * @param linkId     ledger row whose picture the reviewer clicked
     * @return presigned GET url of the stored picture bytes
     */
    String viewUrlForLink(long documentId, long linkId);

    /**
     * Reviewer supplement of the picture behind one ledger row: the model
     * summary is structural and length-capped, so the reviewer writes down the
     * evidence it lost (fine print, states, non-numbered notes). The text lands
     * on the asset row and is merged into every downstream digest; the model
     * summary itself stays untouched, so the record always shows both. A blank
     * text clears the supplement (and its author/time); a row of another
     * document is refused naming both ids.
     *
     * @param documentId owning document of the queue under review
     * @param linkId     ledger row the reviewer is looking at
     * @param supplement supplement text (blank = clear)
     * @param operatorId reviewer user id (audit trail)
     * @return the saved supplement trimmed, or null when it was cleared
     */
    String saveSummarySupplement(long documentId, long linkId, String supplement, long operatorId);

    /**
     * Single-picture rerun of the queue row under review. Only the picture
     * behind this row is transcribed again: its asset drops back to pending
     * under a fresh generation token and one message of the shared image-parse
     * queue is dispatched for it, while every other picture of the document
     * keeps its booking and timestamp. A row that is still being transcribed
     * (or waiting for its turn) is refused with the concrete state, so two
     * runs never race for the same picture; a completed or failed picture can
     * be rerun.
     *
     * @param documentId owning document of the queue under review
     * @param linkId     ledger row the reviewer clicked
     * @param operatorId reviewer user id (dispatch and audit trail)
     * @return receipt naming the picture, the run token and the reset state
     */
    ImageAssetRerunReceipt retranscribe(long documentId, long linkId, long operatorId);

    /**
     * Human click: pending_confirm is refused and kept out of the ledger
     * effect. A rejected pair may be re-booked later by a new candidate.
     */
    void reject(long documentId, long linkId);

    /**
     * Batch read side for the requirement-extraction context: effective
     * (status linked) picture summaries of one document grouped per chunk,
     * highest confidence first, at most topK pictures per chunk. Pictures
     * without a finished transcription summary are skipped — an anchor
     * without a body would inject text the model cannot read. The per-chunk
     * cap guards the prompt budget: hundreds of linked prototypes on one
     * chapter must not crowd the text the round is extracting from.
     *
     * @param documentId owning document
     * @param topK       per-chunk ceiling, clamped to 1..10 server-side
     * @return digest rows ordered by (chunk id, rank inside the chunk)
     */
    List<LinkedImageView> linkedDigestsByChunk(long documentId, int topK);

    /**
     * Digest cards of the prototype pictures an ONE requirement cited: the
     * {@code imageIds} branch of its evidence anchor JSONB, resolved to
     * transcribed asset rows. Cards come ascending by asset id, capped by
     * topK (a non-positive topK falls back to the door default, mirroring
     * {@link #linkedDigestsByChunk}); unknown ids, untranscribed rows,
     * missing requirements and pictureless anchors all read as an empty
     * list — a stale citation injects fewer cards, it never fails the door.
     *
     * @param requirementId tp_requirement row id
     * @param topK          card cap (1..10 effective)
     * @return digest rows (channel = anchor, confidence = 1.0, chunk plane
     *         not applicable so the chunk id reads 0)
     */
    List<LinkedImageView> digestsByRequirementAnchors(long requirementId, int topK);

    /**
     * Cards of explicitly cited picture assets (save-door prototype ledger
     * writer): resolves the given asset ids to their transcribed digest rows
     * plus the chunk the picture took effect on. Each card carries the best
     * effective ('linked') row's chunk id and channel when one exists; an
     * unlinked asset reads chunk 0 and channel 'citation'. Untranscribed or
     * unknown ids contribute nothing — a stale citation registers fewer
     * rows, it never fails the save door.
     *
     * @param imageIds cited asset ids (any order; null/empty reads empty)
     * @return digest rows ascending by asset id (chunk, imageId, heading,
     *         summary, confidence, channel; view url not signed here)
     */
    List<LinkedImageView> cardsByIds(List<Long> imageIds);

    /**
     * Transcribed cards of this project's pictures that currently take
     * effect through an effective ('linked') row: the read behind the
     * save-door identifier fallback (a step repeating a card control
     * identifier without citing the picture still books the card).
     * Unlinked assets never qualify here — without a picture↔chapter
     * provenance row a silent identifier repeat has nothing to vouch for
     * it; they stay on the explicit citation path (cardsByIds).
     *
     * @param projectId owning project of the documents behind the links
     * @return effective cards, same shape as {@link #cardsByIds}
     */
    List<LinkedImageView> linkedCardsByProject(long projectId);

    /**
     * Outbound exclusion counter for the joint fold: how many pictures
     * OWNED by this document currently take effect ('linked' rows) against
     * OTHER documents' chapters. Every effective link feeds the target
     * document's digest injection, so a member with a non-zero count leaves
     * the set's joint extraction (double-entry guard); zero means the
     * document rides the fold. Pending queue rows never count.
     */
    long countOutboundCrossDocLinks(long documentId);
}
