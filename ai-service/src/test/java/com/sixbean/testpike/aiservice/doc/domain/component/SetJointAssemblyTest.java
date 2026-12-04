package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure seams of the joint-extraction assembly: the merge walks the set in
 * document order, keeps every document's own chunk-seq order inside its
 * segment, and stamps each merged chunk with its source document name (the
 * block headers label which member of the bundle a block came from). A chunk
 * without the stamp — the whole single-document world — renders a
 * byte-identical legacy header, so no existing prompt drifts.
 */
class SetJointAssemblyTest {

    private static Map<String, Object> chunk(long id, long seq, String chapter, String content) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("seq", seq);
        row.put("chapter", chapter);
        row.put("content", content);
        return row;
    }

    private static Map<String, Object> doc(long id, String name) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("name", name);
        return row;
    }

    @Test
    void mergeConcatenatesInDocumentOrderAndTagsEveryChunk() {
        List<Map<String, Object>> docs = List.of(doc(10L, "PRD.docx"), doc(11L, "接口清单.docx"));
        Map<Long, List<Map<String, Object>>> byDoc = Map.of(
                10L, List.of(chunk(101, 1, "A", "a1"), chunk(102, 2, "B", "a2")),
                11L, List.of(chunk(201, 1, "C", "b1")));

        List<Map<String, Object>> merged = SetJointChunkMerger.merge(docs, byDoc::get);

        assertEquals(3, merged.size());
        assertEquals(List.of(101L, 102L, 201L),
                merged.stream().map(c -> ((Number) c.get("id")).longValue()).toList(),
                "joint assembly = document order first, chunk seq order within each document");
        assertEquals("PRD.docx", merged.get(0).get("docName"));
        assertEquals("接口清单.docx", merged.get(2).get("docName"));
        assertEquals(List.of(10L, 10L, 11L),
                merged.stream().map(c -> ((Number) c.get("documentId")).longValue()).toList(),
                "every merged row carries its owner document stamp for the joint anchor grouping");
    }

    /** Joint-fold exclusion seam: a member whose pictures already link out to
     * other members' chapters must leave the joint fold (its knowledge is
     * already injected there as digests, folding it again duplicates the
     * same requirement points); zero-link members stay as the fallback. */
    @Test
    void membersWithOutboundCrossDocLinksLeaveTheFoldAndZeroLinkMembersStay() {
        List<Map<String, Object>> docs = new ArrayList<>(
                List.of(doc(10L, "ext-prototypes.imgset"), doc(11L, "PRD.docx"), doc(12L, "接口清单.docx")));
        java.util.Set<Long> linkedOut = java.util.Set.of(10L);

        List<Map<String, Object>> kept = SetJointChunkMerger.independentMembers(
                docs, docId -> linkedOut.contains(docId));

        assertEquals(List.of(11L, 12L),
                kept.stream().map(d -> ((Number) d.get("id")).longValue()).toList(),
                "excluded members leave the fold, order of the survivors is untouched");
    }

    @Test
    void foldFallsBackToAllMembersWhenEveryMemberIsLinkedOut() {
        List<Map<String, Object>> docs = new ArrayList<>(
                List.of(doc(10L, "A"), doc(11L, "B")));

        List<Map<String, Object>> kept = SetJointChunkMerger.independentMembers(
                docs, docId -> true);

        assertEquals(2, kept.size(),
                "a fold may never run empty: when every member is linked the set keeps its full roster");
    }

    @Test
    void mergeDoesNotMutateTheSourceRows() {
        List<Map<String, Object>> docs = List.of(doc(10L, "PRD.docx"));
        Map<String, Object> original = chunk(101, 1, "A", "a1");
        Map<Long, List<Map<String, Object>>> byDoc = Map.of(10L, List.of(original));

        SetJointChunkMerger.merge(docs, byDoc::get);

        assertTrue(!original.containsKey("docName"),
                "the merge must copy rows; gateway caches may never grow the joint tag");
    }

    @Test
    void mergedChunksSkipDocumentsWithoutRows() {
        List<Map<String, Object>> docs = List.of(doc(10L, "A.docx"), doc(11L, "B.docx"));
        Map<Long, List<Map<String, Object>>> byDoc = Map.of(10L, List.of(chunk(101, 1, "A", "x")));

        List<Map<String, Object>> merged = SetJointChunkMerger.merge(docs, byDoc::get);

        assertEquals(1, merged.size(), "a member without chunk rows contributes nothing");
    }

    @Test
    void documentLabelNamesTheMemberForJointRunsOnly() {
        Map<String, Object> joint = new LinkedHashMap<>();
        joint.put("docName", "PRD.docx");
        assertEquals("《PRD.docx》", SetJointChunkMerger.documentLabel(joint));

        Map<String, Object> legacy = new HashMap<>();
        assertEquals("", SetJointChunkMerger.documentLabel(legacy),
                "single-document chunks carry no stamp = empty label = byte-identical header");
        assertEquals("", SetJointChunkMerger.documentLabel(null));
    }

    @Test
    void mergedRowKeepsEveryLegacyColumn() {
        List<Map<String, Object>> docs = new ArrayList<>();
        docs.add(doc(10L, "A.docx"));
        Map<String, Object> source = chunk(101, 5, "第二章", "正文");
        source.put("pageKey", "p-9");
        Map<Long, List<Map<String, Object>>> byDoc = Map.of(10L, List.of(source));

        Map<String, Object> merged = SetJointChunkMerger.merge(docs, byDoc::get).get(0);

        assertEquals(source, merged.entrySet().stream()
                .filter(e -> !"docName".equals(e.getKey()) && !"documentId".equals(e.getKey()))
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), e.getValue()),
                        LinkedHashMap::putAll),
                "merging must only add the docName/documentId stamps; anchors/ledger read the legacy columns unchanged");
    }
}
