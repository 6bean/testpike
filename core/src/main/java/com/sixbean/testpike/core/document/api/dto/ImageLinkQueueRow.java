package com.sixbean.testpike.core.document.api.dto;

import java.time.LocalDateTime;

/**
 * One row of the picture-text confirmation queue: both sides of the pair
 * inline (the picture's file name and structured summary excerpt, the text
 * side's chapter name) plus the matching decision fields (channel,
 * confidence, confirmation state, booked time). The operator reads one row
 * and answers with one click on linkId — no second call is needed to judge.
 *
 * @param supplement reviewer supplement of the picture (null when none was
 *                   written); the model summary itself stays in summary
 * @param ocrStatus  archive state of the picture's OCR text layer (null = never
 *                   archived, 1 = archived, 2 = engine produced no text,
 *                   3 = engine read failed); the full text is read per row
 * @param ocrTextChars character count of the archived text (null when not archived)
 */
public record ImageLinkQueueRow(long linkId, long imageId, long chunkId,
                                String fileName, String summary, String chapter,
                                String channel, double confidence, String status,
                                LocalDateTime createdAt, String supplement,
                                Integer ocrStatus, Integer ocrTextChars) {
}
