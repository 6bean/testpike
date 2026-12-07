package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class KnowledgeSearchConfigResolver {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchConfigResolver.class);

    
    public static final String KEY_REWEIGHT_EXCELLENT = "kb.reweight-excellent";
    public static final String KEY_REWEIGHT_SPEC = "kb.reweight-spec";
    public static final String KEY_REWEIGHT_FEEDBACK = "kb.reweight-feedback";
    public static final String KEY_LANG_BONUS = "kb.lang-bonus";
    public static final String KEY_FUSION_MODE = "kb.fusion-mode";
    public static final String KEY_GLOBAL_WEIGHT = "kb.global-weight";
    /** Ceiling of chunks from the same document kept in one result set. */
    public static final String KEY_MAX_CHUNKS_PER_DOC = "kb.search.max-chunks-per-doc";

    
    public static final String MODE_RRF = "rrf";
    public static final String MODE_WEIGHTED = "weighted";

    private final CoreGateway coreGateway;
    private final KnowledgeSearchProperties properties;

    public KnowledgeSearchConfigResolver(CoreGateway coreGateway, KnowledgeSearchProperties properties) {
        this.coreGateway = coreGateway;
        this.properties = properties;
    }

    
    public double reweightExcellent() {
        return resolveDouble(KEY_REWEIGHT_EXCELLENT, 1.0, 2.0, properties.getReweightExcellent());
    }

    
    public double reweightSpec() {
        return resolveDouble(KEY_REWEIGHT_SPEC, 1.0, 2.0, properties.getReweightSpec());
    }

    
    public double reweightFeedback() {
        return resolveDouble(KEY_REWEIGHT_FEEDBACK, 0.0, 1.0, properties.getReweightFeedback());
    }

    
    public double langBonus() {
        return resolveDouble(KEY_LANG_BONUS, 0.0, 0.5, properties.getLangBonus());
    }

    
    public double globalWeight() {
        return resolveDouble(KEY_GLOBAL_WEIGHT, 0.0, 0.5, properties.getGlobalWeight());
    }

    
    public String fusionMode() {
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(KEY_FUSION_MODE);
        if (raw != null) {
            String mode = raw.trim().toLowerCase();
            if (MODE_RRF.equals(mode) || MODE_WEIGHTED.equals(mode)) {
                return mode;
            }
            log.warn("K8 {}={} invalid (rrf|weighted allowed), falling back to the config file {}",
                    KEY_FUSION_MODE, raw, properties.getFusionMode());
        }
        String fallback = properties.getFusionMode() == null
                ? MODE_RRF : properties.getFusionMode().trim().toLowerCase();
        return MODE_WEIGHTED.equals(fallback) ? MODE_WEIGHTED : MODE_RRF;
    }

    
    public int rrfK() {
        return properties.getRrfK();
    }

    
    public boolean weightedMode() {
        return MODE_WEIGHTED.equals(fusionMode());
    }

    private double resolveDouble(String key, double min, double max, double fallback) {
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(key);
        if (raw != null) {
            try {
                double value = Double.parseDouble(raw.trim());
                if (value >= min && value <= max) {
                    return value;
                }
                log.warn("K8 {}={} out of range ({}~{} allowed), falling back to the config file {}", key, raw, min, max, fallback);
            } catch (NumberFormatException e) {
                log.warn("K8 {}={} is not a valid decimal, falling back to the config file {}", key, raw, fallback);
            }
        }
        return fallback;
    }

    /**
     * Per-document chunk ceiling for one search result set: after an oversized
     * ledger row is auto-split (KB-REBUILD-SPLIT) a single document can own
     * many high-scoring chunks; the cap keeps one document from flooding the
     * scene topK. Chunks without a ledger docId are never capped.
     */
    public int maxChunksPerDoc() {
        int fallback = properties.getMaxChunksPerDoc();
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(KEY_MAX_CHUNKS_PER_DOC);
        if (raw != null) {
            try {
                int value = Integer.parseInt(raw.trim());
                if (value >= 1 && value <= 20) {
                    return value;
                }
                log.warn("K8 {}={} out of range (allowed 1-20), falling back to {}",
                        KEY_MAX_CHUNKS_PER_DOC, raw, fallback);
            } catch (NumberFormatException e) {
                log.warn("K8 {}={} is not a valid integer, falling back to {}",
                        KEY_MAX_CHUNKS_PER_DOC, raw, fallback);
            }
        }
        return fallback;
    }
}
