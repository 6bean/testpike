package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-document same-key item fold: one extraction batch (document set)
 * previews the items every member produced, and the same requirement often
 * surfaces in two members under the same (normalised) title. The fold keys on
 * the shared TitleIdempotentMerge normalisation single source (L1 exact key:
 * NFKC full-width folding, whitespace collapse, trim, case fold) and merges —
 * never drops — content: the anchor arrays union per source document, the
 * verbatim evidence lists concatenate, the acceptance texts append. Semantically
 * similar titles must NOT merge here (the similarity cards stay the only
 * manual face), and single-document runs keep their legacy hook byte-for-byte.
 */
class CrossDocumentItemFoldTest {

    private static Map<String, Object> item(String title, String acceptance, String evidence,
                                            List<Map<String, Object>> anchorSources, Long chunkId) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("acceptanceCriteria", acceptance);
        row.put("evidence", evidence);
        if (anchorSources != null) {
            row.put("anchorSources", anchorSources);
        }
        if (chunkId != null) {
            row.put("chunkId", chunkId);
        }
        row.put("chapter", "1 概述");
        row.put("confidence", 0.9);
        return row;
    }

    private static Map<String, Object> anchor(long documentId, List<Long> chunkIds, String evidence) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("documentId", documentId);
        entry.put("chunkIds", new ArrayList<>(chunkIds));
        entry.put("evidence", evidence);
        return entry;
    }

    @Test
    void sameNormalizedTitleAcrossDocumentsMergesEvidenceAndKeepsBothAnchors() {
        Map<String, Object> fromA = item("用户登录校验", "空手机号必须提示",
                "登录页手机号为空时提示必填",
                List.of(anchor(11L, List.of(101L), "登录页手机号为空时提示必填")), 101L);
        Map<String, Object> fromB = item("用户登录校验", "错误密码三次锁定",
                "连续三次密码错误锁定账号十分钟",
                List.of(anchor(22L, List.of(210L), "连续三次密码错误锁定账号十分钟")), 210L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(fromA, fromB));

        assertEquals(1, folded.size(), "same normalised title across documents merges to one row");
        Map<String, Object> survivor = folded.get(0);
        String evidence = String.valueOf(survivor.get("evidence"));
        assertTrue(evidence.contains("登录页手机号为空时提示必填"), "survivor keeps its own excerpt");
        assertTrue(evidence.contains("连续三次密码错误锁定账号十分钟"),
                "merged rows never lose content: the dropped row's excerpt is concatenated");
        String acceptance = String.valueOf(survivor.get("acceptanceCriteria"));
        assertTrue(acceptance.contains("空手机号必须提示") && acceptance.contains("错误密码三次锁定"),
                "acceptance texts append");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> anchors =
                (List<Map<String, Object>>) survivor.get("anchorSources");
        assertEquals(2, anchors.size(), "anchor union keeps one entry per contributing document");
        assertEquals(List.of(101L), anchorIds(anchors, 11L));
        assertEquals(List.of(210L), anchorIds(anchors, 22L));

        Map<String, Object> ledger = fold.ledger();
        assertEquals(2, ledger.get("before"));
        assertEquals(1, ledger.get("after"));
        assertEquals(1, ledger.get("mergedPairs"));
    }

    @Test
    void fullWidthAndWhitespaceVariantsShareOneKey() {
        Map<String, Object> a = item("登录 校验", null, "原文甲", null, 1L);
        Map<String, Object> b = item("登录　校验", null, "原文乙", null, 2L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(a, b));
        assertEquals(1, folded.size(), "ideographic-space variant rides the same L1 key");
        assertTrue(String.valueOf(folded.get(0).get("evidence")).contains("原文甲"));
        assertTrue(String.valueOf(folded.get(0).get("evidence")).contains("原文乙"));
    }

    @Test
    void similarButNotEqualTitlesNeverMerge() {
        Map<String, Object> a = item("登录校验", null, "甲", null, 1L);
        Map<String, Object> b = item("登录校验规则", null, "乙", null, 2L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(a, b));
        assertEquals(2, folded.size(), "near titles stay separate — similarity cards are the manual face");
        assertEquals(0, fold.ledger().get("mergedPairs"));
    }

    @Test
    void keylessRowsAlwaysPassThrough() {
        Map<String, Object> blank = item("  ", null, "无题行", null, null);
        Map<String, Object> titled = item("导出报表", null, "甲", null, 5L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(blank, titled));
        assertEquals(2, folded.size());
    }

    @Test
    void duplicateAnchorSourcesUnionIsLineDeduplicated() {
        Map<String, Object> a = item("同一要求", null, "共享句\n甲独有",
                List.of(anchor(11L, List.of(101L, 102L), "共享句\n甲独有")), null);
        Map<String, Object> b = item("同一要求", null, "共享句\n乙独有",
                List.of(anchor(11L, List.of(103L), "共享句\n乙独有"),
                        anchor(22L, List.of(210L), "乙独有")), null);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(a, b));
        Map<String, Object> survivor = folded.get(0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> anchors =
                (List<Map<String, Object>>) survivor.get("anchorSources");
        assertEquals(2, anchors.size(), "one entry per contributing document after the union");
        List<Long> doc11Chunks = anchorIds(anchors, 11L);
        assertEquals(List.of(101L, 102L, 103L), doc11Chunks, "chunk ids union ascending, no loss");
        String evidence = String.valueOf(survivor.get("evidence"));
        assertEquals(1, countOccurrences(evidence, "共享句"), "top-level evidence concatenation dedups lines");
    }

    @Test
    void survivorWithoutAnchorSourcesAdoptsDroppedRowAnchors() {
        Map<String, Object> a = item("缺锚行", null, "甲", null, null);
        Map<String, Object> b = item("缺锚行", null, "乙",
                List.of(anchor(22L, List.of(210L), "乙")), 210L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        List<Map<String, Object>> folded = fold.fold(List.of(a, b));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> anchors =
                (List<Map<String, Object>>) folded.get(0).get("anchorSources");
        assertEquals(1, anchors.size());
        assertEquals(List.of(210L), anchorIds(anchors, 22L));
    }

    @Test
    void legacyHookStaysAcceptanceOnlyForSingleDocumentRuns() {
        Map<String, Object> survivor = item("甲题", "验收甲", "证据甲", null, 1L);
        Map<String, Object> duplicate = item("甲题", "验收乙", "证据乙", null, 2L);
        Map<String, Object> merged = CrossDocumentItemFold.appendAcceptanceText(survivor, duplicate);
        assertEquals("证据甲", merged.get("evidence"),
                "the grouped single-document fold never grows evidence (zero drift)");
        assertTrue(String.valueOf(merged.get("acceptanceCriteria")).contains("验收乙"));
        assertFalse(merged.containsKey("anchorSources"));
    }

    @Test
    void ledgerRosterNamesEveryMergedKey() {
        Map<String, Object> a = item("用户登录校验", null, "甲", null, 1L);
        Map<String, Object> b = item("用户登录校验", null, "乙",
                List.of(anchor(22L, List.of(210L), "乙")), 2L);
        Map<String, Object> c = item("报表导出", null, "丙", null, 3L);
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        fold.fold(List.of(a, b, c));
        Map<String, Object> ledger = fold.ledger();
        assertEquals(3, ledger.get("before"));
        assertEquals(2, ledger.get("after"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pairs = (List<Map<String, Object>>) ledger.get("pairs");
        assertEquals(1, pairs.size());
        assertEquals("用户登录校验", pairs.get(0).get("title"));
        @SuppressWarnings("unchecked")
        List<Long> documents = (List<Long>) pairs.get(0).get("documentIds");
        assertEquals(List.of(22L), documents, "pair roster names the contributing documents it saw");
    }

    @SuppressWarnings("unchecked")
    private static List<Long> anchorIds(List<Map<String, Object>> anchors, long documentId) {
        for (Map<String, Object> entry : anchors) {
            if (((Number) entry.get("documentId")).longValue() == documentId) {
                return ((List<Number>) entry.get("chunkIds")).stream().map(Number::longValue).toList();
            }
        }
        throw new AssertionError("document " + documentId + " absent from the anchor union");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) {
            count++;
        }
        return count;
    }
}
