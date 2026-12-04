package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * AP-4(3) server-side attribution of the chunk a piece of evidence
 * was excerpted from. The LLM never echoes internal chunk ids, so the matcher
 * resolves {@code chunkId} by locating the evidence inside the injected chunk
 * contents (whitespace-normalised containment) — deterministic and immune to model
 * discipline. Items whose excerpt matches no chunk (or when the input is a
 * summarised Map-Reduce block that carries no chunk id) keep a null anchor instead
 * of guessing.
 */
class EvidenceChunkMatcherTest {

    private final EvidenceChunkMatcher matcher = new EvidenceChunkMatcher();

    private static Map<String, Object> chunk(long id, int seq, String content) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("seq", seq);
        map.put("content", content);
        return map;
    }

    private static Map<String, Object> summaryBlock(int seq, String content) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("seq", seq);
        map.put("content", content);
        return map;
    }

    @Test
    void attachesChunkIdOfTheContainingChunk() {
        List<Map<String, Object>> chunks = List.of(
                chunk(101L, 1, "用户提交订单时库存不足应提示下单失败。"),
                chunk(102L, 2, "支付超时订单自动取消并释放库存。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("title", "库存校验");
        item.put("evidence", "库存不足应提示下单失败");
        matcher.attachChunkIds(chunks, List.of(item));
        assertEquals(102L, chunks.get(1).get("id"), "sanity of fixture ids");
        assertEquals(101L, ((Number) item.get("chunkId")).longValue(),
                "evidence contained in chunk 101 must anchor to it");
    }

    @Test
    void noMatchKeepsNullAnchor() {
        List<Map<String, Object>> chunks = List.of(chunk(201L, 1, "本块与摘录无关。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("evidence", "模型自己编的引文");
        matcher.attachChunkIds(chunks, List.of(item));
        assertNull(item.get("chunkId"), "a fabricated excerpt must not fake an anchor");
    }

    @Test
    void summarisedBlocksWithoutIdYieldNullAnchor() {
        List<Map<String, Object>> blocks = List.of(
                summaryBlock(1, "分组摘要：订单流程要点归并。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("evidence", "订单流程要点");
        matcher.attachChunkIds(blocks, List.of(item));
        assertNull(item.get("chunkId"),
                "Map-Reduce summaries carry no chunk id — honest null, no misattribution");
    }

    @Test
    void whitespaceAroundExcerptStillMatches() {
        List<Map<String, Object>> chunks = List.of(
                chunk(301L, 1, "支付超时\n订单自动取消 并释放库存。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("evidence", "支付超时 订单自动取消\n并释放库存");
        matcher.attachChunkIds(chunks, List.of(item));
        assertEquals(301L, ((Number) item.get("chunkId")).longValue(),
                "line/space noise between excerpt and source must not break containment");
    }

    @Test
    void missingOrNullEvidenceIsLeftUntouched() {
        List<Map<String, Object>> chunks = List.of(chunk(401L, 1, "正文内容。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("title", "无摘录条目");
        matcher.attachChunkIds(chunks, List.of(item));
        assertNull(item.get("chunkId"), "no evidence → no anchor attempt");
    }

    private static Map<String, Object> stampedChunk(long id, long docId, String content) {
        Map<String, Object> map = chunk(id, 1, content);
        map.put("documentId", docId);
        return map;
    }

    @Test
    @SuppressWarnings("unchecked")
    void jointExcerptGroupsIntoPerDocumentAnchorSources() {
        List<Map<String, Object>> chunks = List.of(
                stampedChunk(202L, 11L, "接口清单首行说明。\n其余内容。"),
                stampedChunk(101L, 10L, "首段：订单提交后十分钟内未支付即自动取消。"),
                stampedChunk(105L, 10L, "补充：订单提交后十分钟内未支付即自动取消。\n库存随后释放。"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("evidence", "订单提交后十分钟内未支付即自动取消。\n接口清单首行说明。");
        matcher.attachAnchorSources(chunks, List.of(item));

        List<Map<String, Object>> sources = (List<Map<String, Object>>) item.get("anchorSources");
        assertEquals(2, sources.size(), "two contributing documents, first-attribution order");
        assertEquals(10L, ((Number) sources.get(0).get("documentId")).longValue());
        assertEquals(List.of(101L, 105L),
                ((List<Long>) sources.get(0).get("chunkIds")).stream().map(Number::longValue).toList(),
                "same-document matches merge into one ascending distinct chunk set");
        assertEquals("订单提交后十分钟内未支付即自动取消。", sources.get(0).get("evidence"),
                "per-document evidence is the verbatim attributed line");
        assertEquals(11L, ((Number) sources.get(1).get("documentId")).longValue());
        assertEquals(List.of(202L), ((List<Long>) sources.get(1).get("chunkIds")).stream()
                .map(Number::longValue).toList());
    }

    @Test
    void unattributedExcerptAndUnstampedPoolGrowNoKey() {
        Map<String, Object> miss = new LinkedHashMap<>();
        miss.put("evidence", "这段摘录不在任何分块里。");
        matcher.attachAnchorSources(
                List.of(stampedChunk(1L, 9L, "别的正文。")), List.of(miss));
        assertNull(miss.get("anchorSources"), "no match → no key, the landing gate stays honest");

        Map<String, Object> legacy = new LinkedHashMap<>();
        legacy.put("evidence", "首段正文。");
        matcher.attachAnchorSources(List.of(chunk(2L, 1, "首段正文。")), List.of(legacy));
        assertNull(legacy.get("anchorSources"),
                "single-document rows carry no owner stamp, so the legacy face never grows the joint key");
    }
}
