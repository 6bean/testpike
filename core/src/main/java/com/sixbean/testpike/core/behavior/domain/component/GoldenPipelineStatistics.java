package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineItem;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineStat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic scorer for one golden pipeline replay : compares
 * the pipeline output (requirements / cases produced from pinned material)
 * against the human annotation set and derives recall, precision and the
 * hallucination (evidence-anchor-less) rate. Matching is pure title
 * normalization — lowercase, whitespace collapse, punctuation stripped — so
 * the numbers are reproducible across runs and models with zero LLM calls
 * (mirrors the mechanical spirit of GoldenSetDriftStatistics). Precision is
 * deliberately measured against the annotation set: a legitimate NEW item the
 * annotators never listed lowers precision, and that is the honest reading the
 * dashboard shows rather than a silent exemption.
 */
public final class GoldenPipelineStatistics {

    /** Characters that never carry meaning in a requirement / case title match. */
    private static final String PUNCTUATION = "()（）[]【】{}「」『』《》\"“”'‘’·.,，。、;；:：!！?？_-—/\\＼~+*&<>|";

    private GoldenPipelineStatistics() {
    }

    /** Normalized comparison form of a title (empty for null/blank/punctuation-only). */
    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String collapsed = raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        StringBuilder out = new StringBuilder(collapsed.length());
        for (int i = 0; i < collapsed.length(); i++) {
            char c = collapsed.charAt(i);
            if (PUNCTUATION.indexOf(c) < 0) {
                out.append(c);
            }
        }
        return out.toString().trim();
    }

    /**
     * Measures one replay.
     *
     * @throws IllegalArgumentException when the annotation set normalizes to nothing
     *                                  (a verdict against no gold would be a fake green)
     */
    public static GoldenPipelineStat analyze(List<String> expectedTitles, List<GoldenPipelineItem> producedItems) {
        if (expectedTitles == null || expectedTitles.isEmpty()) {
            throw new IllegalArgumentException("golden annotation set must not be empty (got 0 titles)");
        }
        if (producedItems == null) {
            throw new IllegalArgumentException("pipeline produced-item list must not be null");
        }
        Set<String> expected = new LinkedHashSet<>();
        for (String title : expectedTitles) {
            String key = normalize(title);
            if (!key.isEmpty()) {
                expected.add(key);
            }
        }
        if (expected.isEmpty()) {
            throw new IllegalArgumentException("golden annotation set has no usable title after normalization");
        }
        Set<String> produced = new LinkedHashSet<>();
        int unanchored = 0;
        for (GoldenPipelineItem item : producedItems) {
            String key = normalize(item == null ? null : item.title());
            if (!key.isEmpty()) {
                produced.add(key);
            }
            if (item != null && !item.evidenceAnchored()) {
                unanchored++;
            }
        }
        int matched = 0;
        for (String key : expected) {
            if (produced.contains(key)) {
                matched++;
            }
        }
        int missed = expected.size() - matched;
        BigDecimal recall = percent(matched, expected.size());
        BigDecimal precision = produced.isEmpty() ? BigDecimal.ZERO.setScale(2) : percent(matched, produced.size());
        BigDecimal hallucination = producedItems.isEmpty()
                ? BigDecimal.ZERO.setScale(2)
                : percent(unanchored, producedItems.size());
        return new GoldenPipelineStat(expected.size(), matched, missed, recall, precision, hallucination);
    }

    private static BigDecimal percent(int part, int total) {
        return BigDecimal.valueOf(part)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }
}
