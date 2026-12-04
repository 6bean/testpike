package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.List;
import java.util.Map;

/**
 * AP-4(3) attributes each extracted item back to the document chunk
 * its {@code evidence} excerpt was taken from. The model is asked for a verbatim
 * excerpt but never echoes internal chunk ids, so attribution is deterministic and
 * server-side: the first injected chunk whose whitespace-normalised content contains
 * the normalised excerpt wins. Blocks without an exposed row id (F5 Map-Reduce
 * summary blocks) or an excerpt that matches nothing keep a null anchor — an honest
 * "cannot jump to source" beats a guessed one.
 */
public class EvidenceChunkMatcher {

    /**
 * Stamps {@code chunkId} onto every item map in place (null when unattributable).
 *
 * <p>: attribution is first-writer-wins — an item whose anchor is
 * already settled is never re-stamped, so a later, wider pass (whole-
 * document fallback, merge-ring replacements) can only fill blanks, never
 * overwrite a group-scoped decision.
 *
 * @param chunks the blocks actually sent to the model (original chunks carry "id")
 * @param items parsed item maps, "evidence" key may be absent or null
 */
    public void attachChunkIds(List<Map<String, Object>> chunks, List<Map<String, Object>> items) {
        if (chunks == null || chunks.isEmpty() || items == null) {
            return;
        }
        for (Map<String, Object> item : items) {
            if (item.get("chunkId") instanceof Number) {
                continue; // anchor already settled by an earlier (narrower) pass
            }
            Object evidence = item.get("evidence");
            Long chunkId = evidence == null ? null : matchChunkId(chunks, String.valueOf(evidence));
            item.put("chunkId", chunkId);
        }
    }

    /**
 * server-side attribution of one group's items against
 * excerpt-containment match runs first; a group holding exactly one
 * addressable block then anchors even a paraphrased excerpt, because the
 * producing call provably read nothing else — the block set IS the
 * evidence space. Multi-block groups keep the honest null for excerpts
 * that match nothing (the wider whole-document pass may still settle it,
 * and the landing gate holds the item back when it cannot).
 *
 * @param groupChunks the original chunks fed to this group's plane
 * @param items the item maps this group produced, stamped in place
 */
    public void attachWithinGroup(List<Map<String, Object>> groupChunks,
                                  List<Map<String, Object>> items) {
        attachChunkIds(groupChunks, items);
        if (groupChunks == null || items == null) {
            return;
        }
        Long soleChunkId = null;
        int addressable = 0;
        for (Map<String, Object> chunk : groupChunks) {
            if (chunk.get("id") instanceof Number id) {
                soleChunkId = id.longValue();
                if (++addressable > 1) {
                    return; // more than one block — no unambiguous sole source
                }
            }
        }
        if (addressable == 0) {
            return;
        }
        for (Map<String, Object> item : items) {
            if (!(item.get("chunkId") instanceof Number)) {
                item.put("chunkId", soleChunkId);
            }
        }
    }

    /**
 * Joint-extraction multi-source attribution: stamps {@code anchorSources}
 * onto every item whose evidence lines can be located inside the merged
 * pool. Each line of the verbatim excerpt is matched against every row that
 * carries both an id and the joint owner stamp (documentId), using exactly
 * the whitespace-normalised containment of the single-source channel, and
 * matched lines regroup per source document in first-attribution order —
 * one entry per contributing document with {documentId, chunkIds ascending
 * and distinct, evidence = its attributed lines verbatim}. The excerpt is
 * never rewritten and nothing is guessed: an item whose lines match no
 * stamped row grows no key at all, and rows of the single-document world
 * carry no stamp, so every legacy face stays untouched by this pass.
 *
 * @param chunks merged rows the model actually read (joint pool only, id + documentId)
 * @param items parsed item maps, "evidence" key may be absent or null
 */
    public void attachAnchorSources(List<Map<String, Object>> chunks,
                                    List<Map<String, Object>> items) {
        if (chunks == null || chunks.isEmpty() || items == null) {
            return;
        }
        for (Map<String, Object> item : items) {
            if (item.get("anchorSources") instanceof List) {
                continue; // first-writer-wins, same discipline as attachChunkIds
            }
            if (!(item.get("evidence") instanceof String evidence) || evidence.isBlank()) {
                continue;
            }
            java.util.Map<Long, java.util.TreeSet<Long>> chunkIds = new java.util.LinkedHashMap<>();
            java.util.Map<Long, StringBuilder> attributed = new java.util.LinkedHashMap<>();
            for (String rawLine : evidence.split("\\R")) {
                String line = rawLine.strip();
                String needle = normalise(line);
                if (needle.isEmpty()) {
                    continue;
                }
                java.util.Set<Long> lineDocs = new java.util.LinkedHashSet<>();
                for (Map<String, Object> chunk : chunks) {
                    if (!(chunk.get("id") instanceof Number chunkId)
                            || !(chunk.get("documentId") instanceof Number docId)) {
                        continue; // summarised block or un-stamped single-doc row
                    }
                    Object content = chunk.get("content");
                    if (content == null || !normalise(String.valueOf(content)).contains(needle)) {
                        continue;
                    }
                    chunkIds.computeIfAbsent(docId.longValue(), k -> new java.util.TreeSet<>())
                            .add(chunkId.longValue());
                    lineDocs.add(docId.longValue());
                }
                for (Long doc : lineDocs) {
                    StringBuilder sb = attributed.computeIfAbsent(doc, k -> new StringBuilder());
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(line); // one line lands once per document, however many blocks echo it
                }
            }
            if (chunkIds.isEmpty()) {
                continue;
            }
            List<Map<String, Object>> sources = new java.util.ArrayList<>();
            for (java.util.Map.Entry<Long, java.util.TreeSet<Long> > group : chunkIds.entrySet()) {
                Map<String, Object> entry = new java.util.LinkedHashMap<>();
                entry.put("documentId", group.getKey());
                entry.put("chunkIds", List.copyOf(group.getValue()));
                entry.put("evidence", attributed.get(group.getKey()).toString());
                sources.add(entry);
            }
            item.put("anchorSources", sources);
        }
    }

    private Long matchChunkId(List<Map<String, Object>> chunks, String evidence) {
        String needle = normalise(evidence);
        if (needle.isEmpty()) {
            return null;
        }
        for (Map<String, Object> chunk : chunks) {
            Object id = chunk.get("id");
            if (!(id instanceof Number)) {
                continue; // summarised block or id-less payload — not anchorable
            }
            Object content = chunk.get("content");
            if (content != null && normalise(String.valueOf(content)).contains(needle)) {
                return ((Number) id).longValue();
            }
        }
        return null;
    }

    /** Strip all whitespace so line-wrap/space noise cannot break containment.
 * Public single source: the generation-chain original-text piece matches
 * excerpts with exactly this normalisation . */
    public static String normalise(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
