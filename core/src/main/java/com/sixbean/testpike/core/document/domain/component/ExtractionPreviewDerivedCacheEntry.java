package com.sixbean.testpike.core.document.domain.component;

/** One stored derived preview value with the tick at which it stops being served. */
record ExtractionPreviewDerivedCacheEntry(ExtractionPreviewDerived derived, long expiresAtNanos) {
}
