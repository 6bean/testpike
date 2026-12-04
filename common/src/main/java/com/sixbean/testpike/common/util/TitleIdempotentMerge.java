package com.sixbean.testpike.common.util;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Title merge single source for the document extraction planes .
 *
 * <p>Two consumption shapes, one key normalization:
 * <ul>
 * <li>Mode A {@link #choosePreservingConfirmed} — retry merge: rows the
 * user already confirmed keep their identity when the same title is
 * re-offered, confirmed rows missing from the fresh round are kept at
 * the tail, everything unconfirmed is replaced by the fresh round.
 * Consumed by the core write-back of extraction previews.</li>
 * <li>Mode B {@link #foldFirstSeenByTitle} — cross-group fold: after
 * per-group direct extraction the same requirement can surface in
 * several groups; first-seen wins, later duplicates are dropped.
 * Consumed by the ai-service grouping plane.</li>
 * </ul>
 *
 * <p>Normalization (shared by both modes) folds NFKC full-width/half-width
 * variants, collapses whitespace runs, trims and case-folds — the legacy
 * verbatim comparison was defeated by a single added space, which is why
 * one implementation source exists here and nowhere else.
 */
public final class TitleIdempotentMerge {

    private TitleIdempotentMerge() {
    }

    /**
     * Normalized-title single source: NFKC folding (full-width to half-width
     * punctuation and letters, ideographic space to plain space), whitespace
     * run collapse, trim, case fold. Null answers the empty key.
     */
    public static String normalizeTitle(String raw) {
        if (raw == null) {
            return "";
        }
        String folded = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        return folded.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Mode A retry merge. Rows of {@code previous} that satisfy
     * {@code confirmedOf} and carry a usable title are indexed by normalized
     * title (later row wins a duplicate key, matching the legacy
     * LinkedHashMap.put behaviour). For every row of {@code current}, an
     * indexed confirmed row with the same title is adopted through
     * {@code onAdoptConfirmed} at that slot instead of the fresh row;
     * confirmed rows nobody re-offered keep their tail order through the
     * same adopt hook. Unconfirmed previous rows never survive — the fresh
     * round replaces them wholesale. A null {@code current} is an empty round.
     */
    public static <T> List<T> choosePreservingConfirmed(List<T> previous, List<T> current,
            Function<? super T, String> titleOf, Predicate<? super T> confirmedOf,
            UnaryOperator<T> onAdoptConfirmed) {
        Map<String, T> confirmedByTitle = new LinkedHashMap<>();
        for (T row : previous == null ? List.<T>of() : previous) {
            String title = titleOf.apply(row);
            if (confirmedOf.test(row) && hasText(title)) {
                confirmedByTitle.put(normalizeTitle(title), row);
            }
        }
        List<T> result = new ArrayList<>();
        for (T row : current == null ? List.<T>of() : current) {
            String title = titleOf.apply(row);
            T confirmed = hasText(title)
                    ? confirmedByTitle.remove(normalizeTitle(title))
                    : null;
            result.add(confirmed != null ? onAdoptConfirmed.apply(confirmed) : row);
        }
        for (T leftover : confirmedByTitle.values()) {
            result.add(onAdoptConfirmed.apply(leftover));
        }
        return result;
    }

    /**
     * Mode B cross-group fold: first seen row wins per normalized title,
     * later duplicates are dropped; rows without a usable title can never
     * collide, so they always pass through. Input order is preserved. This
     * is the identity hook of {@link #foldFirstSeenByTitle(List, Function,
     * BinaryOperator)} — one fold implementation (R40).
     */
    public static <T> List<T> foldFirstSeenByTitle(List<T> items,
            Function<? super T, String> titleOf) {
        return foldFirstSeenByTitle(items, titleOf, (survivor, dropped) -> survivor);
    }

    /**
 * Mode B cross-group fold with a merge hook ,
 * merge-preserved markers): first seen wins per normalized title, and
 * every dropped duplicate is routed through
 * {@code foldInto(survivor, duplicate)} into its survivor, so
 * identifiers planted in the dropped bodies stay recallable from the
 * surviving row instead of being silently swallowed. Keyless rows pass
 * through untouched; input order is preserved.
 */
    public static <T> List<T> foldFirstSeenByTitle(List<T> items,
            Function<? super T, String> titleOf, BinaryOperator<T> foldInto) {
        Map<String, Integer> survivorSlotByKey = new LinkedHashMap<>();
        List<T> folded = new ArrayList<>();
        for (T row : items == null ? List.<T>of() : items) {
            String title = titleOf.apply(row);
            if (!hasText(title)) {
                folded.add(row);
                continue;
            }
            Integer at = survivorSlotByKey.putIfAbsent(normalizeTitle(title), folded.size());
            if (at == null) {
                folded.add(row);
            } else {
                folded.set(at, foldInto.apply(folded.get(at), row));
            }
        }
        return folded;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Character-bigram Jaccard over normalized text (the same NFKC / whitespace
     * / case folding the title key uses). Bigrams keep the measure usable on
     * Chinese without a segmentation dependency; a blank side answers 0.0 so
     * empty rows can never be judged similar to anything.
     */
    public static double similarity(String left, String right) {
        return jaccard(Prepared.of(left).grams(), Prepared.of(right).grams());
    }

    /**
     * Normalized text with its bigram set: the per-row measure input, prepared
     * once per row instead of once per comparison. A blank side answers an
     * empty set, so empty rows can never be judged similar to anything.
     */
    private record Prepared(boolean blank, java.util.Set<String> grams) {

        static Prepared of(String text) {
            String normalized = normalizeTitle(text);
            if (normalized.isEmpty()) {
                return new Prepared(true, java.util.Set.of());
            }
            return new Prepared(false, bigrams(normalized));
        }
    }

    /** Per-cluster-head preparation kept alongside the cluster list. */
    private record Head(Prepared title, Prepared criteria) {
    }

    /** Jaccard of two bigram sets; either side empty answers 0.0. */
    private static double jaccard(java.util.Set<String> a, java.util.Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        java.util.Set<String> small = a.size() <= b.size() ? a : b;
        java.util.Set<String> large = small == a ? b : a;
        int inter = 0;
        for (String gram : small) {
            if (large.contains(gram)) {
                inter++;
            }
        }
        int union = a.size() + b.size() - inter;
        return union == 0 ? 0.0 : (double) inter / union;
    }

    /**
     * How much of {@code part}'s bigram content appears inside {@code whole}
     * (containment, not Jaccard). Used where a merged text must retain a
     * source text's content rather than merely resemble it: a blank source
     * has nothing to retain and answers 1.0; a blank container retains
     * nothing and answers 0.0.
     */
    public static double containment(String whole, String part) {
        String container = normalizeTitle(whole);
        String source = normalizeTitle(part);
        if (source.isEmpty()) {
            return 1.0;
        }
        if (container.isEmpty()) {
            return 0.0;
        }
        java.util.Set<String> sourceGrams = bigrams(source);
        java.util.Set<String> containerGrams = bigrams(container);
        int kept = 0;
        for (String gram : sourceGrams) {
            if (containerGrams.contains(gram)) {
                kept++;
            }
        }
        return (double) kept / sourceGrams.size();
    }

    private static java.util.Set<String> bigrams(String text) {
        if (text.length() <= 2) {
            return java.util.Set.of(text);
        }
        java.util.Set<String> grams = new java.util.HashSet<>();
        for (int i = 0; i + 2 <= text.length(); i++) {
            grams.add(text.substring(i, i + 2));
        }
        return grams;
    }

    /**
     * "Same rule repeated" score for one row pair: the stronger of the stated
     * rule text (acceptance criteria) and its name (title). Either side being
     * essentially identical is evidence the two rows describe the same rule —
     * a verbatim rule restated under another name, or the same name carrying
     * a reworded rule. Keeping the stronger side also preserves the shipped
     * exact-title behaviour: an identical title still scores 1.0, so wiring
     * this measure never loosens what already folded.
     */
    public static double sameRuleScore(String titleA, String criteriaA,
                                       String titleB, String criteriaB) {
        return Math.max(similarity(titleA, titleB), similarity(criteriaA, criteriaB));
    }

    /**
     * Reader of a similarity threshold row (0.5~1.0): out-of-range or
     * unparseable values fail closed to the caller's factory cut, so a bad
     * config row can never widen what counts as the same rule. Shared by
     * every plane that cuts a similarity (extraction merge ring, case-level
     * generation guard) — one reader, one range, no second copy.
     */
    public static double parseThreshold(String raw, double factoryDefault) {
        try {
            double value = Double.parseDouble(String.valueOf(raw).trim());
            if (value >= 0.5 && value <= 1.0) {
                return value;
            }
        } catch (RuntimeException unparseable) {
            // fall through to the factory default
        }
        return factoryDefault;
    }

    /**
     * Cluster rows whose {@link #sameRuleScore} reaches {@code threshold}.
     *
     * <p>Greedy in input order: each row is compared against the first row
     * (the representative) of every cluster built so far and joins the first
     * cluster it matches; otherwise it opens a new cluster. A row with neither
     * a title nor a rule text can never match, so it stays a singleton — a
     * cluster list of size 1 means "unique". Input order is preserved, and the
     * representative of a cluster is always its earliest row, so callers can
     * keep their first-seen survivor semantics unchanged.
     *
     * <p>Each row is prepared (normalized text plus its bigram set) once, and
     * the cluster heads are indexed by bigram: a head that shares no bigram
     * with the row scores exactly 0.0, so for any positive threshold it can
     * never match. Only the heads sharing at least one bigram are compared,
     * and they are still visited in cluster order, which keeps the first-match
     * rule byte-for-byte the same. A whole-generation preview (about a
     * thousand rows) otherwise pays a quadratic number of full normalizations;
     * the same rule on the same rows trims that to the few plausible heads.
     */
    public static <T> List<List<T>> clusterNearDuplicates(List<T> rows,
            Function<? super T, String> titleOf, Function<? super T, String> criteriaOf,
            double threshold) {
        List<T> input = rows == null ? List.of() : rows;
        if (threshold <= 0) {
            return clusterByFullScan(input, titleOf, criteriaOf, threshold);
        }
        List<List<T>> clusters = new ArrayList<>();
        List<Head> heads = new ArrayList<>();
        Map<String, java.util.TreeSet<Integer>> headsByGram = new LinkedHashMap<>();
        for (T row : input) {
            Prepared title = Prepared.of(titleOf.apply(row));
            Prepared criteria = Prepared.of(criteriaOf.apply(row));
            int matched = -1;
            if (!title.blank() || !criteria.blank()) {
                java.util.TreeSet<Integer> candidates = new java.util.TreeSet<>();
                for (String gram : unions(title.grams(), criteria.grams())) {
                    java.util.TreeSet<Integer> sharing = headsByGram.get(gram);
                    if (sharing != null) {
                        candidates.addAll(sharing);
                    }
                }
                for (int index : candidates) {
                    Head head = heads.get(index);
                    double score = Math.max(jaccard(head.title().grams(), title.grams()),
                            jaccard(head.criteria().grams(), criteria.grams()));
                    if (score >= threshold) {
                        matched = index;
                        break;
                    }
                }
            }
            if (matched < 0) {
                List<T> fresh = new ArrayList<>();
                fresh.add(row);
                int index = clusters.size();
                clusters.add(fresh);
                heads.add(new Head(title, criteria));
                for (String gram : unions(title.grams(), criteria.grams())) {
                    headsByGram.computeIfAbsent(gram, key -> new java.util.TreeSet<>()).add(index);
                }
            } else {
                clusters.get(matched).add(row);
            }
        }
        return clusters;
    }

    /**
     * Exact greedy clustering for thresholds at or below zero, where a pair
     * with no shared content (score 0.0) still counts as a match: the index
     * pruning above only holds for positive thresholds, so this branch keeps
     * the plain every-head scan and with it the historical behaviour.
     */
    private static <T> List<List<T>> clusterByFullScan(List<T> rows,
            Function<? super T, String> titleOf, Function<? super T, String> criteriaOf,
            double threshold) {
        List<List<T>> clusters = new ArrayList<>();
        List<Head> heads = new ArrayList<>();
        for (T row : rows) {
            Prepared title = Prepared.of(titleOf.apply(row));
            Prepared criteria = Prepared.of(criteriaOf.apply(row));
            int matched = -1;
            if (!title.blank() || !criteria.blank()) {
                for (int index = 0; index < heads.size(); index++) {
                    Head head = heads.get(index);
                    double score = Math.max(jaccard(head.title().grams(), title.grams()),
                            jaccard(head.criteria().grams(), criteria.grams()));
                    if (score >= threshold) {
                        matched = index;
                        break;
                    }
                }
            }
            if (matched < 0) {
                List<T> fresh = new ArrayList<>();
                fresh.add(row);
                clusters.add(fresh);
                heads.add(new Head(title, criteria));
            } else {
                clusters.get(matched).add(row);
            }
        }
        return clusters;
    }

    /** Union of two bigram sets, skipping blanks. */
    private static java.util.Set<String> unions(java.util.Set<String> left,
                                                java.util.Set<String> right) {
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        java.util.Set<String> both = new java.util.HashSet<>(left);
        both.addAll(right);
        return both;
    }
}
