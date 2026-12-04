package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.common.util.TitleIdempotentMerge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Cross-document same-key item fold for one document-set extraction batch.
 *
 * <p>When a set of member documents is extracted jointly, the same
 * requirement often surfaces in two members under the same normalised
 * title. This fold rides the shared {@link TitleIdempotentMerge} key
 * single source (NFKC full-width folding, whitespace collapse, trim, case
 * fold — no second normalisation, R40) and merges content instead of
 * dropping it: the verbatim evidence lists concatenate with line-level
 * deduplication, the anchor arrays union per contributing document (chunk
 * ids ascending, never lost) and the acceptance texts append with the
 * legacy grouped-run wording byte-for-byte.
 *
 * <p>Semantically similar titles never merge here — the similarity cards
 * stay the only manual face, so this class only closes the exact-key
 * (auto-merge) tier. Every merged pair is booked into a per-run ledger
 * ({@link #ledger()}: before/after counts plus the merged title roster
 * with the contributing documents) which the fidelity row stores on the
 * same single seam, so the merge account is auditable without a second
 * ledger table.
 *
 * <p>One instance belongs to one extraction run; it is not shared across
 * runs and carries no cross-run state.
 */
public final class CrossDocumentItemFold {

    private int beforeCount;
    private int afterCount;
    private final List<Map<String, Object>> mergedPairs = new ArrayList<>();
    private final List<Map<String, Object>> conflictCards = new ArrayList<>();

    /**
     * Book the cross-document numeric conflict cards of this run onto the
     * SAME ledger seam, so the fidelity row carries the conflict account
     * without a second ledger table. An empty roster grows no ledger key,
     * keeping every non-conflict run byte-identical.
     */
    public void recordConflicts(List<Map<String, Object>> cards) {
        if (cards != null) {
            conflictCards.addAll(cards);
        }
    }

    /**
     * Fold one item roster: first-seen rows win per normalised title, every
     * dropped duplicate is routed through {@link #mergeIntoSurvivor} so its
     * content lands on the survivor, and the before/after counts of THIS
     * roster are booked (pairs recorded by earlier phases of the same run
     * stay in the roster). Keyless rows always pass through.
     */
    public List<Map<String, Object>> fold(List<Map<String, Object>> items) {
        List<Map<String, Object>> folded = TitleIdempotentMerge.foldFirstSeenByTitle(
                items,
                row -> row.get("title") instanceof String title ? title : null,
                this::mergeIntoSurvivor);
        this.beforeCount = items == null ? 0 : items.size();
        this.afterCount = folded.size();
        return folded;
    }

    /**
     * Legacy grouped-run merge hook kept as the single-source static face:
     * the acceptance text of the dropped duplicate is appended to the
     * survivor (blank or already-contained texts change nothing) and
     * nothing else grows — the survivor's title, evidence and anchor stay
     * exactly what its own anchor stands for. Single-document runs ride
     * this face byte-for-byte (zero drift).
     */
    public static Map<String, Object> appendAcceptanceText(
            Map<String, Object> survivor, Map<String, Object> duplicate) {
        Map<String, Object> merged = new LinkedHashMap<>(survivor);
        if (!(duplicate.get("acceptanceCriteria") instanceof String duplicateText)
                || duplicateText.isBlank()) {
            return merged;
        }
        Object own = merged.get("acceptanceCriteria");
        String ownText = own instanceof String text ? text : "";
        if (!ownText.contains(duplicateText)) {
            merged.put("acceptanceCriteria",
                    ownText.isBlank() ? duplicateText : ownText + "；" + duplicateText);
        }
        return merged;
    }

    /**
     * Cross-document merge: acceptance appends like the legacy face, the
     * evidence lists concatenate line-deduplicated, the anchor arrays
     * union per contributing document (chunk ids ascending, per-document
     * excerpts line-deduplicated), a survivor without an attributed chunk
     * adopts the dropped row's chunk id, and the pair is booked. Input
     * maps are never mutated.
     */
    public Map<String, Object> mergeIntoSurvivor(
            Map<String, Object> survivor, Map<String, Object> duplicate) {
        Map<String, Object> merged = appendAcceptanceText(survivor, duplicate);
        String ownEvidence = survivor.get("evidence") instanceof String text ? text : null;
        String droppedEvidence = duplicate.get("evidence") instanceof String text ? text : null;
        if (droppedEvidence != null && !droppedEvidence.isBlank()) {
            merged.put("evidence", ownEvidence == null || ownEvidence.isBlank()
                    ? droppedEvidence
                    : concatMissingLines(ownEvidence, droppedEvidence));
        }
        List<Map<String, Object>> union =
                unionAnchorSources(survivor.get("anchorSources"), duplicate.get("anchorSources"));
        if (union != null) {
            merged.put("anchorSources", union);
        }
        if (!(merged.get("chunkId") instanceof Number)
                && duplicate.get("chunkId") instanceof Number adopted) {
            merged.put("chunkId", adopted);
        }
        recordPair(survivor, duplicate);
        return merged;
    }

    /** The merge account of this run: roster sizes plus every merged pair. */
    public Map<String, Object> ledger() {
        Map<String, Object> face = new LinkedHashMap<>();
        face.put("before", beforeCount);
        face.put("after", afterCount);
        face.put("mergedPairs", mergedPairs.size());
        List<Map<String, Object>> roster = new ArrayList<>();
        for (Map<String, Object> pair : mergedPairs) {
            roster.add(new LinkedHashMap<>(pair));
        }
        face.put("pairs", roster);
        if (!conflictCards.isEmpty()) {
            face.put("conflicts", conflictCards.size());
            List<Map<String, Object>> conflicts = new ArrayList<>();
            for (Map<String, Object> card : conflictCards) {
                conflicts.add(new LinkedHashMap<>(card));
            }
            face.put("conflictCards", conflicts);
        }
        return face;
    }

    private void recordPair(Map<String, Object> survivor, Map<String, Object> duplicate) {
        Map<String, Object> pair = new LinkedHashMap<>();
        pair.put("title", survivor.get("title") instanceof String title ? title : "");
        List<Long> documents = new ArrayList<>();
        List<Map<String, Object>> droppedAnchors = anchorList(duplicate.get("anchorSources"));
        if (droppedAnchors != null) {
            for (Map<String, Object> entry : droppedAnchors) {
                if (entry.get("documentId") instanceof Number id
                        && !documents.contains(id.longValue())) {
                    documents.add(id.longValue());
                }
            }
        }
        pair.put("documentIds", documents);
        mergedPairs.add(pair);
    }

    /**
     * One entry per contributing document after the union: survivor entries
     * keep their order, dropped-only documents append, same-document chunk
     * ids union ascending and their excerpt lines deduplicate. Null when
     * neither side carries the key (the single-document world never grows
     * it).
     */
    private static List<Map<String, Object>> unionAnchorSources(
            Object survivorValue, Object duplicateValue) {
        List<Map<String, Object>> survivorAnchors = anchorList(survivorValue);
        List<Map<String, Object>> duplicateAnchors = anchorList(duplicateValue);
        if (survivorAnchors == null && duplicateAnchors == null) {
            return null;
        }
        Map<Long, Map<String, Object>> byDocument = new LinkedHashMap<>();
        unionInto(byDocument, survivorAnchors);
        unionInto(byDocument, duplicateAnchors);
        List<Map<String, Object>> union = new ArrayList<>();
        for (Map<String, Object> merged : byDocument.values()) {
            @SuppressWarnings("unchecked")
            TreeSet<Long> chunks = (TreeSet<Long>) merged.get("chunkIds");
            @SuppressWarnings("unchecked")
            Set<String> lines = (Set<String>) merged.get("lines");
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("documentId", merged.get("documentId"));
            entry.put("chunkIds", new ArrayList<>(chunks));
            entry.put("evidence", String.join("\n", lines));
            union.add(entry);
        }
        return union;
    }

    private static void unionInto(Map<Long, Map<String, Object>> byDocument,
            List<Map<String, Object>> anchors) {
        if (anchors == null) {
            return;
        }
        for (Map<String, Object> entry : anchors) {
            if (!(entry.get("documentId") instanceof Number id)) {
                continue;
            }
            Map<String, Object> merged = byDocument.computeIfAbsent(
                    id.longValue(), key -> {
                        Map<String, Object> blank = new LinkedHashMap<>();
                        blank.put("documentId", key);
                        blank.put("chunkIds", new TreeSet<Long>());
                        blank.put("lines", new LinkedHashSet<String>());
                        return blank;
                    });
            @SuppressWarnings("unchecked")
            TreeSet<Long> chunks = (TreeSet<Long>) merged.get("chunkIds");
            if (entry.get("chunkIds") instanceof List<?> listed) {
                for (Object chunk : listed) {
                    if (chunk instanceof Number n) {
                        chunks.add(n.longValue());
                    }
                }
            }
            @SuppressWarnings("unchecked")
            Set<String> lines = (Set<String>) merged.get("lines");
            if (entry.get("evidence") instanceof String text && !text.isBlank()) {
                lines.addAll(splitLines(text));
            }
        }
    }

    private static List<Map<String, Object>> anchorList(Object value) {
        return value instanceof List<?> list ? castEntries(list) : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castEntries(List<?> list) {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Object row : list) {
            if (row instanceof Map<?, ?> map) {
                entries.add((Map<String, Object>) map);
            }
        }
        return entries;
    }

    private static String concatMissingLines(String own, String dropped) {
        List<String> lines = splitLines(own);
        Set<String> seen = new LinkedHashSet<>(lines);
        for (String line : splitLines(dropped)) {
            if (seen.add(line)) {
                lines.add(line);
            }
        }
        return String.join("\n", lines);
    }

    private static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            if (!line.isBlank()) {
                lines.add(line.trim());
            }
        }
        return lines;
    }
}
