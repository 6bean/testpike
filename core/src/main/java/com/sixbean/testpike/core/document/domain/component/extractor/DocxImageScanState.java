package com.sixbean.testpike.core.document.domain.component.extractor;

/**
 * Mutable walk cursor of {@link DocxEmbeddedImageScanner}: keeps the flat
 * body-flow paragraph ordinal, the count of explicit page-break marks seen so
 * far and the nearest heading anchor while the scanner descends paragraphs and
 * table cells in document order. Top-level class per the no-nested-types rule.
 */
final class DocxImageScanState {

    /** Zero-based ordinal over the flat body flow (table cells keep counting). */
    int paraIndex = -1;

    /** Explicit page breaks counted up to the position currently being visited. */
    int pageBreaks;

    /** Nearest preceding heading text; null before the first heading. */
    String heading;
}
