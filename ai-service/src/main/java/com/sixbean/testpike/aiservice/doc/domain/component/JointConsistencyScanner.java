package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.common.util.TitleIdempotentMerge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic consistency scan over a joint (document-set) extraction
 * roster, run once per extraction task.
 *
 * <p>Two faces, both booked without a model call so the account stays
 * reproducible:
 * <ul>
 *   <li>cross-document numeric conflicts — when two member documents assert
 *       different values for the SAME bound family and unit under the SAME
 *       entity key (chapter breadcrumb tail, falling back to the shared
 *       {@link TitleIdempotentMerge} normalised title — no second
 *       normalisation, R40), the pair is booked as one conflict card onto
 *       the {@link CrossDocumentItemFold} per-run ledger seam, so the
 *       fidelity row carries the conflict account
 *       without a second ledger table;</li>
 *   <li>untestable wording — the item title and acceptance rule are matched
 *       against a hot-reload word list (config key {@code
 *       ai.doc.ambiguity.words}, shipped default below; an empty value
 *       falls back to the default list); every hit is recorded per item so
 *       the preview can offer the one-click rewrite entry.</li>
 * </ul>
 *
 * <p>Zero-drift contract: single-document runs never create this scanner;
 * a clean roster grows no key on any item and no section in the ledger.
 * Rows whose contributing documents overlap stay an editorial duplication,
 * never a conflict, and rows without attributed anchors are skipped — the
 * scanner only reports clashes it can point at with a verbatim excerpt.
 */
public final class JointConsistencyScanner {

    /** Factory default wording list for the hot-reload config key. */
    public static final String DEFAULT_AMBIGUITY_WORDS =
            "友好,快速,方便,尽量,合理,及时,良好,流畅,简洁,美观,易用,高效,明显,适当,必要时,尽快,较快,较高";

    /** Bound word directly before the number, e.g. "no more than 5 seconds". */
    private static final Pattern WORD_FIRST_BOUND = Pattern.compile(
            "(不超过|不多于|不大于|最多|至多|不少于|不低于|不小于|至少|超过|高于|低于|小于)\\s*"
                    + "(\\d+(?:\\.\\d+)?)"
                    + "(秒|分钟|小时|天|条|位|个|人|次|元|ms|s|min|h|GB|MB|KB)?");
    /** Number first with the bound word behind it, e.g. "5 seconds or less". */
    private static final Pattern NUMBER_FIRST_BOUND = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*"
                    + "(秒|分钟|小时|天|条|位|个|人|次|元|ms|s|min|h|GB|MB|KB)?\\s*"
                    + "(以内|以下|之内|以上)");

    private static final Map<String, String> UNIT_CANONICAL = Map.ofEntries(
            Map.entry("秒", "s"), Map.entry("s", "s"), Map.entry("ms", "ms"),
            Map.entry("分钟", "min"), Map.entry("min", "min"),
            Map.entry("小时", "h"), Map.entry("h", "h"),
            Map.entry("天", "d"));

    private final List<String> ambiguityWords;
    private final List<Map<String, Object>> conflictCards = new ArrayList<>();
    /** Booked cards per conflict group key (shared with the pairing face). */
    private final Map<String, List<Map<String, Object>>> cardsByGroupKey =
            new LinkedHashMap<>();

    public JointConsistencyScanner(String rawAmbiguityWords) {
        this.ambiguityWords = parseWords(rawAmbiguityWords);
    }

    /**
     * Pre-fold face: group the roster by the conflict group key (chapter
     * tail), then compare numeric bounds between rows whose contributing
     * member documents are disjoint. Every clash books one card onto the
     * scanner and onto the fold ledger seam of the same run.
     *
     * <p>Why the tail and not the title: in joint extraction the Map round
     * decorates each item title with the member document name and the
     * numeric bound, so two documents describing the SAME entity carry
     * different titles forever. Their chapter breadcrumb, however, ends on
     * the shared entity segment, which is the identity that pairing must
     * follow. Rows without a chapter fall back to the normalised title.
     */
    public void bookCrossDocumentConflicts(
            List<Map<String, Object>> items, CrossDocumentItemFold fold) {
        if (items == null || items.size() < 2) {
            return;
        }
        Map<String, List<Map<String, Object>>> byGroup = new LinkedHashMap<>();
        for (Map<String, Object> row : items) {
            String key = conflictGroupKey(row);
            if (key.isEmpty()) {
                continue;
            }
            byGroup.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        List<Map<String, Object>> booked = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> group
                : byGroup.entrySet()) {
            if (group.getValue().size() < 2) {
                continue;
            }
            List<Map<String, Object>> groupCards = new ArrayList<>();
            for (int i = 0; i < group.getValue().size(); i++) {
                for (int j = i + 1; j < group.getValue().size(); j++) {
                    groupCards.addAll(conflictsWithinPair(
                            group.getValue().get(i), group.getValue().get(j)));
                }
            }
            booked.addAll(groupCards);
            if (!groupCards.isEmpty()) {
                cardsByGroupKey
                        .computeIfAbsent(group.getKey(), k -> new ArrayList<>())
                        .addAll(groupCards);
            }
        }
        if (!booked.isEmpty()) {
            conflictCards.addAll(booked);
            fold.recordConflicts(booked);
        }
    }

    /**
     * Conflict grouping key: the last breadcrumb segment of the chapter
     * names the entity the item belongs to; rows without a usable chapter
     * fall back to the shared normalised title key (no second normalisation,
     * R40). Blank when neither face carries text.
     */
    private static String conflictGroupKey(Map<String, Object> row) {
        if (row.get("chapter") instanceof String chapter
                && !chapter.isBlank()) {
            String tail = chapter.trim();
            int cut = tail.lastIndexOf(" > ");
            if (cut >= 0) {
                tail = tail.substring(cut + 3);
            }
            tail = tail.trim();
            if (!tail.isEmpty()) {
                return TitleIdempotentMerge.normalizeTitle(tail);
            }
        }
        if (row.get("title") instanceof String title && !title.isBlank()) {
            return TitleIdempotentMerge.normalizeTitle(title.trim());
        }
        return "";
    }

    /** The conflict account of this run (empty when nothing clashed). */
    public List<Map<String, Object>> conflictCards() {
        List<Map<String, Object>> copy = new ArrayList<>();
        for (Map<String, Object> card : conflictCards) {
            copy.add(new LinkedHashMap<>(card));
        }
        return copy;
    }

    /**
     * Post-fold face: grow the ambiguity key on rows whose title,
     * acceptance rule or source evidence quote matched the word list, and
     * the conflict key on rows under a booked title. The evidence quote is
     * scanned because ambiguity is a property of the member document's
     * original wording, while the Map round may paraphrase it away from
     * the title and acceptance fields. A row that matched nothing is not
     * touched at all, which keeps a clean roster byte-identical to the
     * plain fold face.
     */
    public void markItems(List<Map<String, Object>> items) {
        if (items == null) {
            return;
        }
        for (Map<String, Object> row : items) {
            String haystack = (row.get("title") instanceof String t ? t : "")
                    + "\n" + (row.get("acceptanceCriteria") instanceof String a ? a : "")
                    + "\n" + (row.get("evidence") instanceof String e ? e : "");
            List<String> hits = new ArrayList<>();
            for (String word : ambiguityWords) {
                if (!word.isBlank() && haystack.contains(word) && !hits.contains(word)) {
                    hits.add(word);
                }
            }
            if (!hits.isEmpty()) {
                row.put("ambiguity", hits);
            }
            String key = conflictGroupKey(row);
            if (!key.isEmpty() && cardsByGroupKey.containsKey(key)) {
                List<Map<String, Object>> own = new ArrayList<>();
                for (Map<String, Object> card : cardsByGroupKey.get(key)) {
                    own.add(new LinkedHashMap<>(card));
                }
                row.put("conflict", own);
            }
        }
    }

    private List<Map<String, Object>> conflictsWithinPair(
            Map<String, Object> left, Map<String, Object> right) {
        List<Long> leftDocuments = documentsOf(left);
        List<Long> rightDocuments = documentsOf(right);
        if (leftDocuments.isEmpty() || rightDocuments.isEmpty()
                || sharesAnyDocument(leftDocuments, rightDocuments)) {
            return List.of();
        }
        List<Map<String, Object>> cards = new ArrayList<>();
        for (JointThresholdConstraint a : boundsOf(left)) {
            for (JointThresholdConstraint b : boundsOf(right)) {
                if (a.family().equals(b.family()) && a.unit().equals(b.unit())
                        && Double.compare(a.value(), b.value()) != 0) {
                    cards.add(conflictCard(left, a, right, b,
                            unionAscending(leftDocuments, rightDocuments)));
                }
            }
        }
        return cards;
    }

    private static Map<String, Object> conflictCard(
            Map<String, Object> left, JointThresholdConstraint a,
            Map<String, Object> right, JointThresholdConstraint b,
            List<Long> documentIds) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("title", left.get("title") instanceof String t ? t.trim() : "");
        card.put("documentIds", documentIds);
        List<Map<String, Object>> clash = new ArrayList<>();
        clash.add(constraintFace(leftDocumentsHint(left), a));
        clash.add(constraintFace(rightDocumentsHint(right), b));
        card.put("clash", clash);
        return card;
    }

    private static Map<String, Object> constraintFace(Long documentId,
                                                      JointThresholdConstraint bound) {
        Map<String, Object> face = new LinkedHashMap<>();
        face.put("documentId", documentId);
        face.put("expression", bound.expression());
        face.put("bound", bound.family());
        face.put("unit", bound.unit());
        return face;
    }

    private static Long leftDocumentsHint(Map<String, Object> row) {
        List<Long> documents = documentsOf(row);
        return documents.isEmpty() ? null : documents.get(0);
    }

    private static Long rightDocumentsHint(Map<String, Object> row) {
        List<Long> documents = documentsOf(row);
        return documents.isEmpty() ? null : documents.get(documents.size() - 1);
    }

    private static boolean sharesAnyDocument(List<Long> left, List<Long> right) {
        for (Long id : left) {
            if (right.contains(id)) {
                return true;
            }
        }
        return false;
    }

    private static List<Long> unionAscending(List<Long> left, List<Long> right) {
        Set<Long> ids = new java.util.TreeSet<>(left);
        ids.addAll(right);
        return new ArrayList<>(ids);
    }

    /** Member documents this row verbatim-stands-for, from its anchor array. */
    private static List<Long> documentsOf(Map<String, Object> row) {
        List<Long> documents = new ArrayList<>();
        if (!(row.get("anchorSources") instanceof List<?> anchors)) {
            return documents;
        }
        for (Object entry : anchors) {
            if (entry instanceof Map<?, ?> map
                    && map.get("documentId") instanceof Number id
                    && !documents.contains(id.longValue())) {
                documents.add(id.longValue());
            }
        }
        return documents;
    }

    /**
     * Bound readings of a row. The scan face is the row title, the acceptance
     * rule AND the verbatim evidence quote: in joint extraction the Map round
     * bakes the numeric bound into the decorated title while rewriting the
     * acceptance rule into prose, so reading the acceptance face alone loses
     * every live bound. One bound is kept per (family, unit, value) so a bound
     * repeated across faces never books a duplicate card.
     */
    private static List<JointThresholdConstraint> boundsOf(Map<String, Object> row) {
        List<JointThresholdConstraint> bounds = new ArrayList<>();
        String[] faces = {
                row.get("title") instanceof String title ? title : "",
                row.get("acceptanceCriteria") instanceof String acceptance ? acceptance : "",
                row.get("evidence") instanceof String evidence ? evidence : ""};
        for (String raw : faces) {
            // Member text often spaces the unit off the number
            // ("no more than 15 minutes"); collapsing blanks keeps the unit
            // face readable so the same bound pairs with its twin instead of
            // landing once with an empty unit and once with the unit.
            String text = raw.replace(" ", "").replace("\u3000", "");
            if (text.isEmpty()) {
                continue;
            }
            Matcher wordFirst = WORD_FIRST_BOUND.matcher(text);
            while (wordFirst.find()) {
                bookBound(bounds, familyOf(wordFirst.group(1)),
                        canonicalUnit(wordFirst.group(3)),
                        Double.parseDouble(wordFirst.group(2)), wordFirst.group());
            }
            Matcher numberFirst = NUMBER_FIRST_BOUND.matcher(text);
            while (numberFirst.find()) {
                bookBound(bounds, numberFirst.group(3).equals("以上") ? "MIN" : "MAX",
                        canonicalUnit(numberFirst.group(2)),
                        Double.parseDouble(numberFirst.group(1)), numberFirst.group());
            }
        }
        return bounds;
    }

    private static void bookBound(List<JointThresholdConstraint> bounds, String family,
                                  String unit, double value, String expression) {
        for (JointThresholdConstraint booked : bounds) {
            if (booked.family().equals(family) && booked.unit().equals(unit)
                    && Double.compare(booked.value(), value) == 0) {
                return;
            }
        }
        bounds.add(new JointThresholdConstraint(family, unit, value, expression));
    }

    private static String familyOf(String boundWord) {
        switch (boundWord) {
            case "不少于", "不低于", "不小于", "至少", "超过", "高于" -> {
                return "MIN";
            }
            default -> {
                return "MAX";
            }
        }
    }

    private static String canonicalUnit(String unit) {
        if (unit == null || unit.isBlank()) {
            return "";
        }
        return UNIT_CANONICAL.getOrDefault(unit, unit);
    }

    private static List<String> parseWords(String raw) {
        String source = raw == null || raw.isBlank() ? DEFAULT_AMBIGUITY_WORDS : raw;
        List<String> words = new ArrayList<>();
        for (String part : source.split("[,，]")) {
            String word = part.trim();
            if (!word.isEmpty() && !words.contains(word)) {
                words.add(word);
            }
        }
        return words.isEmpty() ? List.of(DEFAULT_AMBIGUITY_WORDS.split(",")) : words;
    }
}
