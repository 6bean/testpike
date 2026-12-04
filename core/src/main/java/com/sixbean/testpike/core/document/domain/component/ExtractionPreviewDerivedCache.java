package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Cache of the derived preview values (dimension suggestions, asset-layer
 * candidate count, merge groups) keyed by document, generation token, a
 * content fingerprint of the extracted rows and the configuration knobs that
 * shape the result. A preview page polls every few seconds; without the cache
 * each poll re-walks the whole item list three times.
 *
 * <p>Lifecycle per R57: the map is bounded (the oldest entry is evicted once
 * the ceiling is reached), entries expire after a time to live counted from
 * their computation, and hits, misses, evictions and expirations are counted
 * so the footprint stays observable. A ceiling or TTL of zero disables
 * storing without failing the preview.</p>
 */
@Component
public class ExtractionPreviewDerivedCache {

    static final String KEY_MAX_ENTRIES = "ai.doc.preview-derive-cache-max-entries";
    static final int DEFAULT_MAX_ENTRIES = 64;
    static final String KEY_TTL_SECONDS = "ai.doc.preview-derive-cache-ttl-seconds";
    static final long DEFAULT_TTL_SECONDS = 1800L;

    private static final char FIELD_SEPARATOR = '\u001f';
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final IntSupplier maxEntries;
    private final LongSupplier ttlSeconds;
    private final LongSupplier ticker;
    private final Map<String, ExtractionPreviewDerivedCacheEntry> slots =
            new LinkedHashMap<>(16, 0.75f, true);
    private long hits;
    private long misses;
    private long evictions;
    private long expirations;

    @Autowired
    public ExtractionPreviewDerivedCache(SystemConfigReader configReader) {
        this(() -> (int) configReader.getPositiveLong(KEY_MAX_ENTRIES, DEFAULT_MAX_ENTRIES),
                () -> configReader.getPositiveLong(KEY_TTL_SECONDS, DEFAULT_TTL_SECONDS));
    }

    ExtractionPreviewDerivedCache(IntSupplier maxEntries, LongSupplier ttlSeconds) {
        this(maxEntries, ttlSeconds, System::nanoTime);
    }

    ExtractionPreviewDerivedCache(IntSupplier maxEntries, LongSupplier ttlSeconds, LongSupplier ticker) {
        this.maxEntries = maxEntries;
        this.ttlSeconds = ttlSeconds;
        this.ticker = ticker;
    }

    /**
     * Answer the derived values for this key, computing them through the
     * loader only when no live entry exists. Computing happens outside the
     * lock so concurrent previews of different documents never serialize
     * behind a multi-second list walk.
     */
    public ExtractionPreviewDerived get(long documentId, String extractToken, String fingerprint,
                                        String knobSignature, Supplier<ExtractionPreviewDerived> loader) {
        String key = keyOf(documentId, extractToken, fingerprint, knobSignature);
        long ttlNanos = ttlSeconds.getAsLong() * NANOS_PER_SECOND;
        long now = ticker.getAsLong();
        synchronized (this) {
            dropExpired(now);
            ExtractionPreviewDerivedCacheEntry live = slots.get(key);
            if (live != null) {
                hits++;
                return live.derived();
            }
            misses++;
        }
        ExtractionPreviewDerived computed = loader.get();
        if (ttlNanos <= 0) {
            return computed;
        }
        synchronized (this) {
            int ceiling = Math.max(maxEntries.getAsInt(), 1);
            slots.put(key, new ExtractionPreviewDerivedCacheEntry(computed, now + ttlNanos));
            Iterator<String> eldest = slots.keySet().iterator();
            while (slots.size() > ceiling && eldest.hasNext()) {
                eldest.next();
                eldest.remove();
                evictions++;
            }
        }
        return computed;
    }

    public synchronized ExtractionPreviewDerivedCacheStats stats() {
        return new ExtractionPreviewDerivedCacheStats(hits, misses, evictions, expirations, slots.size());
    }

    /**
     * Content fingerprint of the extracted rows: the values the derived walk
     * actually reads (title, acceptance criteria, chapter) plus the row count.
     * Row ids and selection flags are deliberately excluded — they change when
     * a reviewer edits the draft without changing what the walk sees.
     */
    public static String fingerprintOf(List<ExtractionItem> items) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required for the preview fingerprint", unavailable);
        }
        feed(digest, Integer.toString(items.size()));
        for (ExtractionItem item : items) {
            feed(digest, item.title());
            feed(digest, item.acceptanceCriteria());
            feed(digest, item.chapter());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void feed(MessageDigest digest, String value) {
        String text = value == null ? "" : value;
        digest.update(text.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) FIELD_SEPARATOR);
    }

    private static String keyOf(long documentId, String extractToken, String fingerprint,
                                String knobSignature) {
        return documentId + "|" + (extractToken == null ? "" : extractToken)
                + "|" + (fingerprint == null ? "" : fingerprint)
                + "|" + (knobSignature == null ? "" : knobSignature);
    }

    private void dropExpired(long now) {
        Iterator<Map.Entry<String, ExtractionPreviewDerivedCacheEntry>> walker =
                slots.entrySet().iterator();
        while (walker.hasNext()) {
            if (walker.next().getValue().expiresAtNanos() <= now) {
                walker.remove();
                expirations++;
            }
        }
    }
}
