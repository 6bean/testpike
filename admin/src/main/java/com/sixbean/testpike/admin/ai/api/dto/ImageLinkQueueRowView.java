package com.sixbean.testpike.admin.ai.api.dto;

import java.time.LocalDateTime;

/**
 * One row of the picture-text confirmation queue, mirroring the core ledger row
 * shape one-to-one (the confirmation page answers a row with one click on
 * linkId, so both sides of the pair travel inline: the picture's file name and
 * structured summary excerpt, the text side's chapter label, plus the decision
 * fields channel/confidence/status). Nothing is renamed or dropped at the
 * bridge — the ledger decides visibility, this view only carries it.
 *
 * @param linkId     tp_document_image_link row id (the confirm/reject target)
 * @param imageId    image asset id (tp_document_image row)
 * @param chunkId    matched source chunk id (tp_document_chunk row)
 * @param fileName   picture file name
 * @param summary    structured summary excerpt of the picture
 * @param chapter    chapter label of the matched text chunk
 * @param channel    anchor (direct structural hit) or semantic (similarity pick)
 * @param confidence match confidence in [0,1]; anchor rows carry 1.0
 * @param status     pending_confirm / linked / rejected
 * @param createdAt  booked time of the candidate row
 * @param supplement reviewer supplement of the picture (null when none was written)
 * @param ocrStatus  archive state of the picture's OCR text layer (null = never
 *                   archived, 1 = archived, 2 = engine produced no text,
 *                   3 = engine read failed); the full text is read per row
 * @param ocrTextChars character count of the archived text (null when not archived)
 */
public record ImageLinkQueueRowView(long linkId, long imageId, long chunkId,
                                    String fileName, String summary, String chapter,
                                    String channel, double confidence, String status,
                                    LocalDateTime createdAt, String supplement,
                                    Integer ocrStatus, Integer ocrTextChars) {
}
