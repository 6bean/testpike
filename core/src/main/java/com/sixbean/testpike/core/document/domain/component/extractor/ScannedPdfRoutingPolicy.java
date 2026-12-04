package com.sixbean.testpike.core.document.domain.component.extractor;

import org.springframework.stereotype.Component;

/**
 * Routing decision for a PDF whose extracted text produced no chunks: a
 * scanned (image-based) PDF should ride the async transcription channel
 * instead of being rejected synchronously. The judgment is pure arithmetic
 * over the extracted text, the page count and three hot-reloadable config
 * values, so it is unit-testable without any model call or broker.
 * <p>Textless criterion: effective (non-whitespace) characters fall below
 * {@code pageCount x 1000 x textlessRatio} — a nominal thousand characters
 * per page is the typographic baseline, so the default ratio 0.05 marks a
 * page carrying under about 50 real characters as a picture page.
 * A PDF with zero parseable pages counts as textless (nothing was read).
 */
@Component
public class ScannedPdfRoutingPolicy {

    public enum Decision {
        /** Keep the legacy synchronous parse (real text layer, or route off). */
        PROCEED,
        /** Route to the async raster transcription channel (status 0, fresh token). */
        ROUTE_RASTER,
        /** Page count beyond the raster cap — reject naming the real count and the cap. */
        REJECT_OVER_LIMIT
    }

    /** Decision plus the numbers behind it, for the honest rejection messages. */
    public record Outcome(Decision decision, int effectiveChars, int pageCount) {
    }

    /** Nominal characters per page used as the ratio baseline (1000 chars). */
    static final int NOMINAL_CHARS_PER_PAGE = 1000;

    public Outcome decide(String text, int pageCount, boolean rasterEnabled,
                          double textlessRatio, int rasterMaxPages) {
        int effectiveChars = countEffectiveChars(text);
        boolean textless = effectiveChars
                < (long) Math.max(pageCount, 1) * NOMINAL_CHARS_PER_PAGE * textlessRatio;
        // A real text layer always keeps the synchronous parse regardless of
        // the switch; the route only speaks for pages that are pictures.
        if (!textless || !rasterEnabled) {
            return new Outcome(Decision.PROCEED, effectiveChars, pageCount);
        }
        if (pageCount > rasterMaxPages) {
            return new Outcome(Decision.REJECT_OVER_LIMIT, effectiveChars, pageCount);
        }
        return new Outcome(Decision.ROUTE_RASTER, effectiveChars, pageCount);
    }

    private static int countEffectiveChars(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }
}
