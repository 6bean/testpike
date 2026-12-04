package com.sixbean.testpike.core.document.api.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Archived OCR text layer of one picture, read on demand by the comparison
 * window. The queue row only carries the archive state and a character count
 * (a picture's plain text can run to thousands of characters, so serving it
 * inline for every row would blow up the list); the reviewer asks for the full
 * text of the one row being compared.
 *
 * @param status         1 = text archived, 2 = the engine ran but produced no
 *                       usable text, 3 = the engine read failed (reason in error)
 * @param engine         identifier of the engine that produced the text
 * @param archivedAt     when the text layer was archived
 * @param text           plain OCR text (null when status is 2 or 3)
 * @param textChars      character count of text (0 when status is 2 or 3)
 * @param error          named reason when status is 2 or 3
 * @param missingKeywords words the picture carries but the summary never wrote,
 *                       in first-appearance order (empty when not comparable)
 * @param missingReason  why the list is empty or unreliable: no-ocr-text /
 *                       no-summary; null in the normal case
 */
public record ImageLinkOcrText(int status, String engine, LocalDateTime archivedAt,
                               String text, int textChars, String error,
                               List<String> missingKeywords, String missingReason) {
}
