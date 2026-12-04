package com.sixbean.testpike.admin.ai.api.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Archived OCR text layer of one picture, read on demand by the comparison
 * window's text tab. The queue row carries only the archive state and a
 * character count; the full text of the one row under review is fetched here.
 * Mirrors the core shape verbatim — nothing is renamed or dropped at the
 * bridge.
 *
 * @param status          1 = text archived, 2 = the engine ran but produced no
 *                        usable text, 3 = the engine read failed (reason in error)
 * @param engine          identifier of the engine that produced the text
 * @param archivedAt      when the text layer was archived
 * @param text            plain OCR text (null when status is 2 or 3)
 * @param textChars       character count of text (0 when status is 2 or 3)
 * @param error           named reason when status is 2 or 3
 * @param missingKeywords words the picture carries but the summary never wrote,
 *                        in first-appearance order (empty when not comparable)
 * @param missingReason   no-ocr-text / no-summary when the list cannot stand;
 *                        null in the normal case
 */
public record ImageLinkOcrTextView(int status, String engine, LocalDateTime archivedAt,
                                   String text, int textChars, String error,
                                   List<String> missingKeywords, String missingReason) {
}
