package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

/**
 * K8 hot-tunable knobs for the oversized-row auto split of the knowledge
 * reconcile/rebuild run (KB-REBUILD-SPLIT). Same resolve pattern as
 * {@code EmbeddingBatchSizeResolver}: absent/invalid K8 values fall back to
 * the shipped defaults and out-of-range values never reach the splitter.
 */
public final class KnowledgeRebuildSplitSettings {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeRebuildSplitSettings.class);

    /** Master switch; "false" restores the skip-and-point-out behavior without redeploy. */
    public static final String KEY_AUTO_SPLIT = "kb.rebuild.auto-split";

    /**
     * Per-chunk token budget, kept under the batching strategy's 8191-token
     * single-document cap so the store-side probe stays the final arbiter with
     * margin for estimator/formatting drift.
     */
    public static final String KEY_CHUNK_MAX_TOKENS = "kb.rebuild.chunk-max-tokens";

    /** Leading carry from the previous chunk; 0 disables overlap (default). */
    public static final String KEY_CHUNK_OVERLAP_TOKENS = "kb.rebuild.chunk-overlap-tokens";

    static final int DEFAULT_CHUNK_MAX_TOKENS = 7000;
    static final int MIN_CHUNK_MAX_TOKENS = 512;
    static final int MAX_CHUNK_MAX_TOKENS = 8000;

    static final int DEFAULT_CHUNK_OVERLAP_TOKENS = 0;
    static final int MAX_CHUNK_OVERLAP_TOKENS = 1024;

    private final CoreGateway coreGateway;

    public KnowledgeRebuildSplitSettings(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    public boolean autoSplitEnabled() {
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(KEY_AUTO_SPLIT);
        if (raw == null || raw.isBlank()) {
            return true;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if ("false".equals(normalized) || "0".equals(normalized) || "off".equals(normalized)) {
            return false;
        }
        if (!"true".equals(normalized) && !"1".equals(normalized) && !"on".equals(normalized)) {
            log.warn("K8 {}={} is not a boolean (auto split stays on)", KEY_AUTO_SPLIT, raw);
        }
        return true;
    }

    public int chunkMaxTokens() {
        return resolveInt(KEY_CHUNK_MAX_TOKENS, DEFAULT_CHUNK_MAX_TOKENS,
                MIN_CHUNK_MAX_TOKENS, MAX_CHUNK_MAX_TOKENS);
    }

    public int chunkOverlapTokens() {
        return resolveInt(KEY_CHUNK_OVERLAP_TOKENS, DEFAULT_CHUNK_OVERLAP_TOKENS,
                0, MAX_CHUNK_OVERLAP_TOKENS);
    }

    private int resolveInt(String key, int fallback, int min, int max) {
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value >= min && value <= max) {
                return value;
            }
            log.warn("K8 {}={} out of range (allowed {}-{}), falling back to {}", key, raw, min, max, fallback);
        } catch (NumberFormatException e) {
            log.warn("K8 {}={} is not a valid integer, falling back to {}", key, raw, fallback);
        }
        return fallback;
    }
}
