package com.sixbean.testpike.core.document.api.dto;

import java.util.List;

/**
 * Words the picture carries but the rendered summary never wrote.
 *
 * @param keywords deterministic word list in the order they first appear in the
 *                 archived OCR text (at most the configured cap)
 * @param reason   why the list is empty or unreliable: {@code no-ocr-text} when
 *                 the picture has no archived text layer, {@code no-summary}
 *                 when the summary is still blank; null in the normal case
 */
public record ImageSummaryGap(List<String> keywords, String reason) {
}
