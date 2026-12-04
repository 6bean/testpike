package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.EmbeddingCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmEmbeddingResult;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.ArrayList;
import java.util.List;

/**
 * Semantic text reconciliation over embeddings : one
 * batched round-trip embeds {@code items + [aggregateText]} through
 * {@link EmbeddingFallbackChain} — the only embedding outbound in this
 * service (mock mode / unconfigured chain fail closed with a human-readable
 * {@link ServiceException}, never a fabricated vector) — and answers the
 * cosine similarity of every item against the aggregate text.
 * <p>This class is the repository's ONLY in-memory cosine implementation
 * and is not reusable against request-time text, and a second copy elsewhere
 * would drift. A size or dimension mismatch is a provider-contract breach —
 * fail closed, the caller decides the degradation.
 */
public class SemanticMatcher {

    private final EmbeddingFallbackChain chain;
    private final EmbeddingProperties properties;

    public SemanticMatcher(EmbeddingFallbackChain chain, EmbeddingProperties properties) {
        this.chain = chain;
        this.properties = properties;
    }

    /**
     * Cosine similarity of each item against the aggregate text, in input order.
     *
     * @param items         criteria items (non-empty; every entry embeds as-is)
     * @param aggregateText the whole text they are reconciled against, embedded
     *                      as the LAST input of the same batch
     * @param projectId     routing anchor of the embedding chain (cost/model selection)
     */
    public List<Double> similarities(List<String> items, String aggregateText, long projectId) {
        List<String> inputs = new ArrayList<>(items);
        inputs.add(aggregateText);
        LlmEmbeddingResult result = chain.embed(
                EmbeddingCompletionRequest.of(properties.getModel(), inputs), projectId);
        List<float[]> vectors = result.embeddings();
        if (vectors.size() != inputs.size()) {
            throw new ServiceException("The embedding response returned " + vectors.size()
                    + " vectors for " + inputs.size()
                    + " requested inputs; semantic reconciliation is unavailable this round",
                    BizErrorCode.AI_PROVIDER_ERROR);
        }
        float[] aggregate = vectors.get(vectors.size() - 1);
        List<Double> similarities = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            similarities.add(cosine(vectors.get(i), aggregate));
        }
        return similarities;
    }

    /**
     * Best-match similarity between two title lists in ONE batched embedding
     * round-trip: for every expected title the highest cosine against any
     * produced title, and for every produced title the highest cosine against
     * any expected title. The caller compares against its hot threshold to
     * decide which side is covered — the matching rule stays with the caller,
     * the embedding outbound and the cosine stay here (single source).
     *
     * @param expectedTitles golden annotation titles (non-empty)
     * @param producedTitles pipeline output titles (non-empty)
     * @param projectId      routing anchor of the embedding chain (cost/model selection)
     * @throws ServiceException when the provider answers a different vector count
     */
    public PairwiseSimilarity bestMatches(List<String> expectedTitles, List<String> producedTitles,
                                          long projectId) {
        if (expectedTitles == null || producedTitles == null
                || expectedTitles.isEmpty() || producedTitles.isEmpty()) {
            return new PairwiseSimilarity(List.of(), List.of());
        }
        List<String> inputs = new ArrayList<>(expectedTitles);
        inputs.addAll(producedTitles);
        LlmEmbeddingResult result = chain.embed(
                EmbeddingCompletionRequest.of(properties.getModel(), inputs), projectId);
        List<float[]> vectors = result.embeddings();
        if (vectors.size() != inputs.size()) {
            throw new ServiceException("The embedding response returned " + vectors.size()
                    + " vectors for " + inputs.size()
                    + " requested titles; semantic verification is unavailable this round",
                    BizErrorCode.AI_PROVIDER_ERROR);
        }
        int expectedCount = expectedTitles.size();
        int producedCount = producedTitles.size();
        List<Double> expectedBest = new ArrayList<>(expectedCount);
        for (int i = 0; i < expectedCount; i++) {
            double best = -1d;
            for (int j = 0; j < producedCount; j++) {
                best = Math.max(best, cosine(vectors.get(i), vectors.get(expectedCount + j)));
            }
            expectedBest.add(best);
        }
        List<Double> producedBest = new ArrayList<>(producedCount);
        for (int j = 0; j < producedCount; j++) {
            double best = -1d;
            for (int i = 0; i < expectedCount; i++) {
                best = Math.max(best, cosine(vectors.get(i), vectors.get(expectedCount + j)));
            }
            producedBest.add(best);
        }
        return new PairwiseSimilarity(expectedBest, producedBest);
    }

    /**
     * Cosine in [-1, 1]; a zero-length vector carries no direction → similarity 0.
     * Shared publicly so ranking surfaces over request-time vectors reuse this
     * implementation instead of carrying a second copy.
     */
    public static double cosine(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new ServiceException("Embedding vectors carry inconsistent dimensions ("
                    + a.length + " vs " + b.length
                    + "); semantic reconciliation is unavailable this round",
                    BizErrorCode.AI_PROVIDER_ERROR);
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
