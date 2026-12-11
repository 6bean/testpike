package com.sixbean.testpike.api.mcp.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Snapshot of a tool face read from core, shared by every registry-backed family on the external
 * MCP face.
 *
 * <p>Why a snapshot instead of a call per request: agents poll tools/list and the rows behind it
 * change only when an operator edits them, so a refresh window costs nothing in correctness and
 * keeps a listing from turning into a call storm against core.
 *
 * <p>Why the previous snapshot survives a failed read: if core is briefly unreachable and the face
 * silently emptied, every integration holding those tools would look broken to its owner. Serving
 * the last known set with the log line is the honest degraded state; calls still resolve against
 * core, so nothing is answered from a stale copy of data.
 */
final class ToolFaceSnapshot<T> {

    private static final Logger log = LoggerFactory.getLogger(ToolFaceSnapshot.class);

    private final Supplier<List<T>> source;
    private final Function<T, String> keyOf;
    private final LongSupplier refreshSeconds;

    private volatile Map<String, T> snapshot = Map.of();
    private volatile long lastAttemptAt;

    ToolFaceSnapshot(Supplier<List<T>> source, Function<T, String> keyOf,
                     LongSupplier refreshSeconds) {
        this.source = source;
        this.keyOf = keyOf;
        this.refreshSeconds = refreshSeconds;
    }

    /** Currently known entries keyed by their wire name; empty on a first successful empty read. */
    Map<String, T> values() {
        refreshIfStale();
        return snapshot;
    }

    /** Resolve one name (empty = unknown on this face). */
    Optional<T> byKey(String key) {
        refreshIfStale();
        return Optional.ofNullable(key == null ? null : snapshot.get(key));
    }

    private void refreshIfStale() {
        long now = System.currentTimeMillis();
        long windowMillis = Math.max(1L, refreshSeconds.getAsLong()) * 1000L;
        if (now - lastAttemptAt < windowMillis && !snapshot.isEmpty()) {
            return;
        }
        lastAttemptAt = now;
        try {
            Map<String, T> next = new LinkedHashMap<>();
            for (T entry : source.get()) {
                if (entry != null) {
                    String key = keyOf.apply(entry);
                    if (key != null && !key.isBlank()) {
                        next.put(key, entry);
                    }
                }
            }
            snapshot = Map.copyOf(next);
        } catch (RuntimeException ex) {
            log.warn("tool face refresh failed, keeping last known set: {}", ex.getMessage());
        }
    }
}
