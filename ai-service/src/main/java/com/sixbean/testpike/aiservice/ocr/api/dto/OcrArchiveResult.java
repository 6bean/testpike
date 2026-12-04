package com.sixbean.testpike.aiservice.ocr.api.dto;

/**
 * Plain OCR read of one image, without prompt provenance markers. Separate
 * from {@link OcrFallbackOutcome} on purpose: the fallback verdict decides
 * whether the text is dense enough to stand in for a vision run, while an
 * archive keeps whatever the engine actually read so a reviewer can
 * cross-check a summary against the characters drawn on the picture.
 *
 * @param text          rendered rows (top to bottom, cells joined with the
 *                      grid separator); null when the engine read failed
 * @param lineCount     lines the engine returned (0 on failure)
 * @param failureReason named engine failure (null unless the read failed)
 */
public record OcrArchiveResult(String text, int lineCount, String failureReason) {

    public static OcrArchiveResult read(String text, int lineCount) {
        return new OcrArchiveResult(text, lineCount, null);
    }

    public static OcrArchiveResult failed(String reason) {
        return new OcrArchiveResult(null, 0, reason);
    }

    /** True when the engine read text that is worth archiving. */
    public boolean hasText() {
        return failureReason == null && text != null && !text.isBlank();
    }
}
