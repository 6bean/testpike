package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;

/**
 * Joint-extraction assembly, single source of the merge/tag shape (R40):
 * folds a document set's per-member chunk rows into one input stream for the
 * Map round. Order is fixed by the set's document order (the core facade
 * returns members by row id ascending); within one document the existing
 * chunk-seq order is preserved. Every merged row is a copy carrying two
 * extra keys — docName (the block header labels which member of the bundle a
 * block came from) and documentId (the owner stamp that lets the evidence
 * attribution group a joint item's excerpt back per source document). A member whose chunk rows vanished between dispatch
 * and this read (deleted / re-parsed in between) contributes nothing rather
 * than burning the whole run; unparsed members were already refused at the
 * dispatch door.
 */
public final class SetJointChunkMerger {

    private SetJointChunkMerger() {
    }

    /**
     * @param docs    member rows in set order, each an {id, name} map as the
     *                core doc-set documents door returns them
     * @param fetcher loads one document's chunk rows (gateway call injected so
     *                the assembly itself stays a pure function and is unit
     *                testable without Spring or the wire)
     */
    public static List<Map<String, Object>> merge(List<Map<String, Object>> docs,
                                                  LongFunction<List<Map<String, Object>>> fetcher) {
        List<Map<String, Object>> merged = new ArrayList<>();
        if (docs == null || fetcher == null) {
            return merged;
        }
        for (Map<String, Object> doc : docs) {
            Object idValue = doc == null ? null : doc.get("id");
            if (!(idValue instanceof Number number)) {
                continue;
            }
            List<Map<String, Object>> chunks = fetcher.apply(number.longValue());
            if (chunks == null) {
                continue;
            }
            Object name = doc.get("name");
            for (Map<String, Object> chunk : chunks) {
                if (chunk == null) {
                    continue;
                }
                Map<String, Object> tagged = new LinkedHashMap<>(chunk);
                tagged.put("documentId", number.longValue());
                tagged.put("docName", name == null ? "" : String.valueOf(name));
                merged.add(tagged);
            }
        }
        return merged;
    }

    /**
     * Joint-fold member exclusion (cross-document picture booking guard):
     * a member whose own pictures already take effect as outbound links into
     * OTHER members' chapters leaves the fold, because its content reaches
     * the Map round as digest cards inside those targets' prompts — folding
     * the member again would book the same requirement points twice.
     * Members with no effective outbound link stay (the zero-match fallback
     * the ruling keeps). If every member is linked the roster is returned
     * unchanged: an empty fold kills the whole run, a worse failure than the
     * duplication this door guards.
     *
     * @param docs           member rows in set order ({id, name} maps)
     * @param outboundLinked true when one member's pictures are currently
     *                       linked into other documents (gateway counter)
     */
    public static List<Map<String, Object>> independentMembers(
            List<Map<String, Object>> docs, java.util.function.LongPredicate outboundLinked) {
        if (docs == null || docs.isEmpty() || outboundLinked == null) {
            return docs == null ? List.of() : docs;
        }
        List<Map<String, Object>> kept = new ArrayList<>();
        for (Map<String, Object> doc : docs) {
            Object idValue = doc == null ? null : doc.get("id");
            if (!(idValue instanceof Number number)) {
                continue;
            }
            if (!outboundLinked.test(number.longValue())) {
                kept.add(doc);
            }
        }
        return kept.isEmpty() ? docs : kept;
    }

    /**
     * The document-name prefix of a joint block header: the name wrapped in
     * CJK double angle brackets when the
     * merged row carries a stamp, the empty string otherwise. A chunk without
     * the stamp is the whole single-document world, so legacy prompts stay
     * byte-identical (the shared zero-drift regression face).
     */
    public static String documentLabel(Map<String, Object> chunk) {
        if (chunk == null) {
            return "";
        }
        Object docName = chunk.get("docName");
        String name = docName == null ? "" : String.valueOf(docName).trim();
        return name.isEmpty() ? "" : "《" + name + "》";
    }
}
