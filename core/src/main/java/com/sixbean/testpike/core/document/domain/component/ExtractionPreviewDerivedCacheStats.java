package com.sixbean.testpike.core.document.domain.component;

/** Observable footprint of {@link ExtractionPreviewDerivedCache}. */
public record ExtractionPreviewDerivedCacheStats(long hits, long misses, long evictions,
                                                 long expirations, int size) {
}
