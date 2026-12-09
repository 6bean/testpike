package com.sixbean.testpike.aiservice.knowledge.domain.component;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;


public class FakeEmbeddingModel implements EmbeddingModel {

    /**
     * Fallback width for standalone unit tests that never write to the vector
     * table. Database-backed tests must build the fake from the configured
     * embedding dimension (llm.embedding.dimension), which the production
     * KnowledgeVectorStoreConfig cross-checks against the live column width,
     * so fixture vectors can never drift from the schema again.
     */
    public static final int DIMENSION = 1536;

    private final int dimension;

    public volatile String failOnMarker;

    public FakeEmbeddingModel() {
        this(DIMENSION);
    }

    public FakeEmbeddingModel(int dimension) {
        this.dimension = dimension;
    }

    public int getDimension() {
        return dimension;
    }

    private float[] unitVector() {
        float[] v = new float[dimension];
        v[0] = 1.0f;
        return v;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> instructions = request.getInstructions();
        String marker = failOnMarker;
        if (marker != null && instructions.stream().anyMatch(t -> t.contains(marker))) {
            throw new IllegalStateException("embedding 供应商模拟批内失败（标记=" + marker + "）");
        }
        List<Embedding> embeddings = new ArrayList<>(instructions.size());
        for (int i = 0; i < instructions.size(); i++) {
            embeddings.add(new Embedding(unitVector(), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return unitVector();
    }
}
