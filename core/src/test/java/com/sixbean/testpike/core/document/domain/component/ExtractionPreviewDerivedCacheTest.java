package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ExtractionPreviewDerivedCacheTest {

    private final AtomicInteger maxEntries = new AtomicInteger(64);
    private final AtomicLong ttlSeconds = new AtomicLong(1800);
    private final AtomicLong clock = new AtomicLong(1_000_000_000L);

    private ExtractionPreviewDerivedCache cache() {
        return new ExtractionPreviewDerivedCache(maxEntries::get, ttlSeconds::get, clock::get);
    }

    private static ExtractionPreviewDerived derived(String tag) {
        return new ExtractionPreviewDerived(List.of("angle-" + tag), 3, List.of());
    }

    @Test
    void samePreviewGenerationIsComputedOnce() {
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        ExtractionPreviewDerived first = cache.get(1L, "token-a", "fp-1", "knobs",
                () -> {
                    loads.incrementAndGet();
                    return derived("one");
                });
        ExtractionPreviewDerived second = cache.get(1L, "token-a", "fp-1", "knobs",
                () -> {
                    loads.incrementAndGet();
                    return derived("two");
                });

        assertSame(first, second);
        assertEquals(1, loads.get());
        assertEquals(1, cache.stats().hits());
        assertEquals(1, cache.stats().misses());
    }

    @Test
    void changedContentFingerprintRecomputes() {
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("one");
        });
        cache.get(1L, "token-a", "fp-2", "knobs", () -> {
            loads.incrementAndGet();
            return derived("two");
        });

        assertEquals(2, loads.get());
        assertEquals(2, cache.stats().misses());
        assertEquals(2, cache.stats().size());
    }

    @Test
    void changedConfigurationKnobsRecomputeWithoutWaitingForExpiry() {
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "dim-on|merge-on:0.9", () -> {
            loads.incrementAndGet();
            return derived("on");
        });
        cache.get(1L, "token-a", "fp-1", "dim-off|merge-on:0.9", () -> {
            loads.incrementAndGet();
            return derived("off");
        });

        assertEquals(2, loads.get());
    }

    @Test
    void rotatedGenerationTokenNeverReplaysThePreviousValue() {
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("old");
        });
        cache.get(1L, "token-b", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("new");
        });

        assertEquals(2, loads.get());
    }

    @Test
    void entryExpiresAfterTheTimeToLive() {
        ttlSeconds.set(10);
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("one");
        });
        clock.addAndGet(11L * 1_000_000_000L);
        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("two");
        });

        assertEquals(2, loads.get());
        assertEquals(1, cache.stats().expirations());
        assertEquals(0, cache.stats().hits());
    }

    @Test
    void oldestEntryIsEvictedAtTheCeiling() {
        maxEntries.set(2);
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("one");
        });
        cache.get(2L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("two");
        });
        cache.get(3L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("three");
        });

        assertEquals(2, cache.stats().size());
        assertEquals(1, cache.stats().evictions());

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("one-again");
        });
        assertEquals(4, loads.get());
    }

    @Test
    void zeroTimeToLiveServesFreshValuesWithoutStoring() {
        ttlSeconds.set(0);
        ExtractionPreviewDerivedCache cache = cache();
        AtomicInteger loads = new AtomicInteger();

        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("one");
        });
        cache.get(1L, "token-a", "fp-1", "knobs", () -> {
            loads.incrementAndGet();
            return derived("two");
        });

        assertEquals(2, loads.get());
        assertEquals(0, cache.stats().size());
    }

    @Test
    void fingerprintTracksContentNotRowIdentity() {
        ExtractionItem first = new ExtractionItem(11L, "Title", "Criteria", "Chapter",
                0.9, true, null, null, 100L, List.of());
        ExtractionItem renamed = new ExtractionItem(12L, "Title", "Criteria", "Chapter",
                0.4, false, 7L, "evidence", 200L, List.of());
        ExtractionItem edited = new ExtractionItem(11L, "Title edited", "Criteria", "Chapter",
                0.9, true, null, null, 100L, List.of());

        assertEquals(ExtractionPreviewDerivedCache.fingerprintOf(List.of(first)),
                ExtractionPreviewDerivedCache.fingerprintOf(List.of(renamed)));
        assertNotEquals(ExtractionPreviewDerivedCache.fingerprintOf(List.of(first)),
                ExtractionPreviewDerivedCache.fingerprintOf(List.of(edited)));
    }
}
