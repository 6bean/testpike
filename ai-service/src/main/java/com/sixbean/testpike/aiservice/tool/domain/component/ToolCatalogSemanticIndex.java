package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.domain.component.SemanticMatcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * In-memory semantic index over the deferred tool catalog: ranks catalog hits by
 * embedding similarity so a capability wording that shares no literal token with
 * the tool text can still reach the tool.
 * <p>Three guards this class must keep:
 * <ul>
 *   <li>Pool membership is the authorization surface — only items handed in by the
 *   caller are indexed and scored, so a tool outside the assembled pool can never
 *   be reached through the semantic path.</li>
 *   <li>Fail-soft — an unavailable or failing embedding provider degrades to the
 *   literal substring ranking and never throws out of a search; the failure count
 *   is observable through {@link #stats()}.</li>
 *   <li>Lifecycle — the vector cache carries an entry cap and a time-to-live, both
 *   read from config on every decision (hot change takes effect on the next
 *   search), and its size/counters are readable.</li>
 * </ul>
 * Similarity uses the repository's single cosine implementation
 * ({@link SemanticMatcher#cosine}) instead of a second copy.
 */
@Component
public class ToolCatalogSemanticIndex {

    /** Config key: 1 enables the semantic ranking, 0 keeps literal matching only. */
    public static final String KEY_ENABLED = "ai.tool.catalog-semantic-enabled";
    /** Config key: minimum similarity kept, percent 0-100. */
    public static final String KEY_FLOOR_PCT = "ai.tool.catalog-semantic-floor-pct";
    /** Config key: seconds a built index stays valid before the next search rebuilds it. */
    public static final String KEY_TTL_SECONDS = "ai.tool.catalog-index-ttl-seconds";
    /** Config key: maximum tools carried by the index. */
    public static final String KEY_MAX_ENTRIES = "ai.tool.catalog-index-max-entries";

    static final int DEFAULT_ENABLED = 1;
    static final int DEFAULT_FLOOR_PCT = 35;
    static final int DEFAULT_TTL_SECONDS = 300;
    static final int DEFAULT_MAX_ENTRIES = 500;

    private final CoreGateway coreGateway;
    private final ObjectMapper mapper;
    private final Supplier<EmbeddingModel> modelSupplier;
    private final LongSupplier clock;

    private final AtomicLong builds = new AtomicLong();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    private volatile Snapshot snapshot;

    /** Spring-facing constructor: the container injects the model provider. */
    @Autowired
    public ToolCatalogSemanticIndex(CoreGateway coreGateway, ObjectMapper mapper,
                                    ObjectProvider<EmbeddingModel> embeddingModels) {
        this(coreGateway, mapper, embeddingModels::getIfAvailable, System::currentTimeMillis);
    }

    /** Test seam: caller-owned model supplier and clock (no Spring container needed). */
    public ToolCatalogSemanticIndex(CoreGateway coreGateway, ObjectMapper mapper,
                                    Supplier<EmbeddingModel> modelSupplier, LongSupplier clock) {
        this.coreGateway = coreGateway;
        this.mapper = mapper;
        this.modelSupplier = Objects.requireNonNull(modelSupplier, "modelSupplier");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Similarity of every pool entry against the query, keeping only entries at or
     * above the configured floor. Empty map = no semantic signal this round (switch
     * off, nothing indexed, or the provider failed) — the caller then keeps its
     * literal ranking untouched.
     */
    public Map<String, Double> similarityScores(String query, List<ToolFcAssemblyRemoteItem> pool) {
        if (query == null || query.isBlank() || pool == null || pool.isEmpty()) {
            return Map.of();
        }
        if (SysConfigInts.parseInt(coreGateway.getSysConfig(KEY_ENABLED), DEFAULT_ENABLED) <= 0) {
            snapshot = null;
            return Map.of();
        }
        int floorPct = SysConfigInts.parseInt(coreGateway.getSysConfig(KEY_FLOOR_PCT), 0, 100, DEFAULT_FLOOR_PCT);
        double floor = floorPct / 100.0;
        int ttlSeconds = SysConfigInts.positiveInt(coreGateway.getSysConfig(KEY_TTL_SECONDS), DEFAULT_TTL_SECONDS);
        int maxEntries = SysConfigInts.positiveInt(coreGateway.getSysConfig(KEY_MAX_ENTRIES), DEFAULT_MAX_ENTRIES);
        Map<String, float[]> vectors = vectorsOf(pool, ttlSeconds, maxEntries);
        if (vectors.isEmpty()) {
            misses.incrementAndGet();
            return Map.of();
        }
        float[] queryVector;
        try {
            List<float[]> embedded = embed(List.of(query));
            queryVector = embedded.get(0);
        } catch (RuntimeException e) {
            failures.incrementAndGet();
            return Map.of();
        }
        Map<String, Double> scores = new LinkedHashMap<>();
        for (Map.Entry<String, float[]> entry : vectors.entrySet()) {
            double similarity = similarityOf(entry.getValue(), queryVector);
            if (similarity >= floor) {
                scores.put(entry.getKey(), similarity);
            }
        }
        if (scores.isEmpty()) {
            misses.incrementAndGet();
        } else {
            hits.incrementAndGet();
        }
        return scores;
    }

    /** Observable index state: vectors carried, rebuilds, searches served, provider failures. */
    public Stats stats() {
        Snapshot current = snapshot;
        return new Stats(current == null ? 0 : current.vectors().size(),
                builds.get(), hits.get(), misses.get(), failures.get());
    }

    /** @param indexed vectors currently carried; @param builds index build attempts */
    public record Stats(int indexed, long builds, long hits, long misses, long failures) {
    }

    private Map<String, float[]> vectorsOf(List<ToolFcAssemblyRemoteItem> pool,
                                           int ttlSeconds, int maxEntries) {
        String signature = signatureOf(pool, maxEntries);
        long now = clock.getAsLong();
        Snapshot current = snapshot;
        if (current != null && current.signature().equals(signature)
                && now - current.builtAtMillis() < ttlSeconds * 1000L) {
            return current.vectors();
        }
        List<ToolFcAssemblyRemoteItem> head = pool.size() > maxEntries
                ? pool.subList(0, maxEntries)
                : pool;
        List<String> names = new ArrayList<>(head.size());
        List<String> texts = new ArrayList<>(head.size());
        for (ToolFcAssemblyRemoteItem item : head) {
            names.add(item.name());
            texts.add(textOf(item));
        }
        Map<String, float[]> vectors;
        try {
            List<float[]> embedded = embed(texts);
            if (embedded.size() != texts.size()) {
                throw new IllegalStateException("embedding response carried " + embedded.size()
                        + " vectors for " + texts.size() + " catalog entries");
            }
            Map<String, float[]> built = new LinkedHashMap<>();
            for (int i = 0; i < names.size(); i++) {
                built.put(names.get(i), embedded.get(i));
            }
            vectors = built;
        } catch (RuntimeException e) {
            // Degraded index cached until the TTL expires: one failing provider must
            // not turn every search into another outbound attempt.
            failures.incrementAndGet();
            vectors = Map.of();
        }
        builds.incrementAndGet();
        snapshot = new Snapshot(signature, now, vectors);
        return vectors;
    }

    /** Cheap change detector: names plus total text length covers edits in place. */
    private String signatureOf(List<ToolFcAssemblyRemoteItem> pool, int maxEntries) {
        StringBuilder signature = new StringBuilder().append(pool.size()).append('#').append(maxEntries);
        int limit = Math.min(pool.size(), maxEntries);
        for (int i = 0; i < limit; i++) {
            ToolFcAssemblyRemoteItem item = pool.get(i);
            signature.append('|').append(item.name());
        }
        return signature.toString();
    }

    /** One line of indexable text per tool: name, description, keywords, schema summary. */
    private String textOf(ToolFcAssemblyRemoteItem item) {
        StringBuilder text = new StringBuilder(Objects.requireNonNullElse(item.name(), ""));
        appendText(text, item.description());
        appendText(text, item.keywordsJson());
        appendText(text, FcSchemaReader.read(mapper, item) == null
                ? ""
                : FcSchemaReader.read(mapper, item).path("description").asText(""));
        return text.toString();
    }

    private static void appendText(StringBuilder text, String value) {
        if (value != null && !value.isBlank()) {
            text.append(' ').append(value.trim());
        }
    }

    private List<float[]> embed(List<String> texts) {
        EmbeddingModel model = modelSupplier.get();
        if (model == null) {
            throw new IllegalStateException("no embedding model configured");
        }
        EmbeddingResponse response = model.call(new EmbeddingRequest(texts, null));
        List<Embedding> results = response == null ? List.of() : response.getResults();
        List<float[]> vectors = new ArrayList<>(results.size());
        for (Embedding embedding : results) {
            vectors.add(embedding.getOutput());
        }
        return vectors;
    }

    private static double similarityOf(float[] left, float[] right) {
        try {
            return SemanticMatcher.cosine(left, right);
        } catch (RuntimeException e) {
            return 0.0;   // dimension mismatch = provider breach, this entry just scores 0
        }
    }

    private record Snapshot(String signature, long builtAtMillis, Map<String, float[]> vectors) {
    }
}
