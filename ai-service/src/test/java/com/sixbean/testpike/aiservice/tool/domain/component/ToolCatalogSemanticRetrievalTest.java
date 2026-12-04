package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Semantic catalog ranking: a capability wording that shares no literal token
 * with the tool text must still reach the tool; the literal ranking must survive
 * an unavailable embedding provider; only pool members are ever scored; and the
 * index keeps its entry cap, rebuilds after its time-to-live and honours the
 * switch.
 * <p>Config answers come from the local core stub (environment-level stand-in,
 * same posture as the hybrid-retrieval suite). The embedding provider is an
 * external channel, so the suite drives a concept-vector stand-in.
 */
class ToolCatalogSemanticRetrievalTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static ToolCatalogConfigStub stub;
    private static FcToolCatalog catalog;
    private static ToolCatalogSemanticIndex index;
    private static ConceptEmbedding model;
    private static final AtomicLong clock = new AtomicLong(1_000_000L);

    @BeforeAll
    static void startStub() throws java.io.IOException {
        stub = ToolCatalogConfigStub.start();
        CoreGateway gateway = new CoreGateway(stub.base());
        model = new ConceptEmbedding();
        index = new ToolCatalogSemanticIndex(gateway, MAPPER, () -> model, clock::get);
        catalog = new FcToolCatalog(gateway, MAPPER, index);
    }

    @AfterAll
    static void stopStub() {
        stub.close();
    }

    @BeforeEach
    void resetConfig() {
        stub.reset();
        stub.put(FcToolCatalog.KEY_EXPAND_MAX, "8");
        stub.put(FcToolCatalog.KEY_DEFAULT_DETAIL, "name");
        model.failure = null;
        model.calls.set(0);
    }

    private static List<ToolFcAssemblyRemoteItem> pool() {
        return List.of(
                ToolCatalogFixtures.item(1, "tool_alpha", "reads the case grid", "[\"report\"]",
                        "Export case rows to a workbook"),
                ToolCatalogFixtures.item(2, "tool_beta", "writes notes", "[]", "Append a note to a case"),
                ToolCatalogFixtures.item(3, "trace_search", "unrelated helper", "[]", "Search execution traces"));
    }

    private static String search(String query) {
        return catalog.execute("{\"query\":\"" + query + "\"}", pool()).content();
    }

    @Test
    void semanticWordingReachesToolWithoutLiteralOverlap() {
        String content = search("把用例数据导出成报表");   // no-cjk-keep: capability corpus driving the semantic ranking assertions
        assertTrue(content.contains("tool_alpha"), "semantic hit missing: " + content);
        assertFalse(content.contains("工具目录中没有匹配"), "search answered as a miss: " + content);   // no-cjk-keep: capability corpus driving the semantic ranking assertions
    }

    @Test
    void closerSemanticHitRanksFirst() {
        stub.put(ToolCatalogSemanticIndex.KEY_FLOOR_PCT, "20");
        String content = search("把用例数据导出成报表");   // no-cjk-keep: capability corpus driving the semantic ranking assertions
        assertTrue(content.indexOf("tool_alpha") < content.indexOf("tool_beta"),
                "closer hit must rank first: " + content);
        assertTrue(content.indexOf("tool_beta") >= 0, "weaker but above-floor hit expected: " + content);
        assertFalse(content.contains("trace_search"), "unrelated tool leaked into the answer: " + content);
    }

    @Test
    void embeddingFailureKeepsLiteralRanking() {
        model.failure = new IllegalStateException("provider unreachable");
        String content = search("alpha");
        assertTrue(content.contains("tool_alpha"), "literal hit lost on provider failure: " + content);
        assertTrue(index.stats().failures() >= 1, "failure count not observable");
    }

    @Test
    void onlyPoolMembersCanBeScored() {
        Map<String, Double> wide = index.similarityScores("把用例数据导出成报表", pool());   // no-cjk-keep: capability corpus driving the semantic ranking assertions
        assertTrue(wide.containsKey("tool_alpha"), "semantic signal missing on the full pool: " + wide);
        List<ToolFcAssemblyRemoteItem> narrowed = List.of(
                ToolCatalogFixtures.item(3, "trace_search", "unrelated helper", "[]", "Search execution traces"));
        Map<String, Double> scores = index.similarityScores("把用例数据导出成报表", narrowed);   // no-cjk-keep: capability corpus driving the semantic ranking assertions
        assertFalse(scores.containsKey("tool_alpha"),
                "a tool outside the handed-in pool was scored: " + scores);
        assertTrue(scores.keySet().stream().allMatch(name -> name.equals("trace_search")),
                "unexpected tool scored: " + scores);
    }

    @Test
    void indexRebuildsAfterTimeToLive() {
        stub.put(ToolCatalogSemanticIndex.KEY_TTL_SECONDS, "1");
        search("alpha");
        long buildsAfterFirst = index.stats().builds();
        search("alpha");
        assertEquals(buildsAfterFirst, index.stats().builds(), "index rebuilt while still fresh");
        clock.addAndGet(2_000L);
        search("alpha");
        assertEquals(buildsAfterFirst + 1, index.stats().builds(), "index not rebuilt after expiry");
    }

    @Test
    void entryCapBoundsIndex() {
        stub.put(ToolCatalogSemanticIndex.KEY_MAX_ENTRIES, "2");
        clock.addAndGet(1_000_000L);
        search("alpha");
        assertEquals(2, index.stats().indexed(), "entry cap not enforced");
    }

    @Test
    void switchOffSkipsEmbeddingEntirely() {
        stub.put(ToolCatalogSemanticIndex.KEY_ENABLED, "0");
        clock.addAndGet(1_000_000L);
        String content = search("alpha");
        assertTrue(content.contains("tool_alpha"), "literal search must keep working with the switch off");
        assertEquals(0, index.stats().indexed(), "index built while switched off");
        assertEquals(0, model.calls.get(), "embedding provider called while switched off");
    }

    /**
     * Concept-bucket stand-in for the external embedding channel: each known
     * capability concept (English or Chinese surface form) sets one bucket, so
     * texts about the same capability land close together.
     */
    private static final class ConceptEmbedding implements EmbeddingModel {

        private static final int DIMENSION = 32;
        private static final Map<String, String> CONCEPTS = Map.ofEntries(
                Map.entry("export", "export"),
                Map.entry("导出", "export"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("report", "report"),
                Map.entry("报表", "report"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("workbook", "report"),
                Map.entry("工作簿", "report"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("case", "case"),
                Map.entry("用例", "case"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("note", "note"),
                Map.entry("备注", "note"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("trace", "trace"),
                Map.entry("执行轨迹", "trace"),   // no-cjk-keep: capability corpus driving the semantic ranking assertions
                Map.entry("search", "search"),
                Map.entry("检索", "search"));   // no-cjk-keep: capability corpus driving the semantic ranking assertions

        private final AtomicInteger calls = new AtomicInteger();
        private volatile RuntimeException failure;

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            calls.incrementAndGet();
            RuntimeException current = failure;
            if (current != null) {
                throw current;
            }
            List<Embedding> embeddings = new ArrayList<>();
            List<String> instructions = request.getInstructions();
            for (int i = 0; i < instructions.size(); i++) {
                embeddings.add(new Embedding(vectorOf(instructions.get(i)), i));
            }
            return new EmbeddingResponse(embeddings);
        }

        @Override
        public float[] embed(Document document) {
            return vectorOf(document.getText());
        }

        private static float[] vectorOf(String text) {
            float[] vector = new float[DIMENSION];
            if (text == null) {
                return vector;
            }
            String lowered = text.toLowerCase(java.util.Locale.ROOT);
            for (Map.Entry<String, String> concept : CONCEPTS.entrySet()) {
                if (lowered.contains(concept.getKey())) {
                    int bucket = Math.floorMod(concept.getValue().hashCode(), DIMENSION);
                    vector[bucket] += 1.0f;
                }
            }
            return vector;
        }
    }
}
