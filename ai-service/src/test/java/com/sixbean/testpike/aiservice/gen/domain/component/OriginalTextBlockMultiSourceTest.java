package com.sixbean.testpike.aiservice.gen.domain.component;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Joint-anchor injection face (P batch piece A, second half): a requirement
 * point anchored across several documents of a document set must get every
 * contributing document's original-text window under ONE isolated section,
 * each block set labelled with its own document name (the document-set
 * extraction header precedent). A single-source call stays byte-for-byte the
 * legacy single-document output - no drift for every pre-joint anchor.
 */
class OriginalTextBlockMultiSourceTest {

    private final OriginalTextBlockAssembler assembler = new OriginalTextBlockAssembler();

    private static Map<String, Object> chunk(long id, long seq, String text) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("seq", seq);
        row.put("content", text);
        return row;
    }

    private static OriginalTextBlockAssembler.SourceInput source(String label, long documentId,
                                                                 List<Map<String, Object>> rows) {
        return new OriginalTextBlockAssembler.SourceInput(label,
                new OriginalTextBlockAssembler.Anchor(documentId,
                        List.of(((Number) rows.get(0).get("id")).longValue()), null),
                rows);
    }

    @Test
    void jointSourcesRenderOneSectionWithPerDocumentHeaders() {
        String block = assembler.assembleSources(List.of(
                source("会员规则.docx", 11L, List.of(chunk(101, 1, "甲文档正文段落"))),
                source("接口清单.docx", 12L, List.of(chunk(201, 1, "乙文档正文段落")))),
                4000, false);
        assertTrue(block.startsWith(OriginalTextBlockAssembler.OPEN_TAG), "one isolated section");
        assertTrue(block.endsWith(OriginalTextBlockAssembler.CLOSE_TAG), "single closing marker");
        assertTrue(block.contains("【文档：会员规则.docx】"), "first source names its document");
        assertTrue(block.contains("【文档：接口清单.docx】"), "second source names its document");
        assertTrue(block.contains("甲文档正文段落") && block.contains("乙文档正文段落"),
                "both documents' text rides the same section");
        assertEquals(1, countOccurrences(block, OriginalTextBlockAssembler.OPEN_TAG),
                "never a second fenced section");
    }

    @Test
    void singleSourceAnswersByteIdenticalLegacyOutput() {
        List<Map<String, Object>> rows = List.of(
                chunk(301, 1, "首块内容"), chunk(302, 2, "次块内容"));
        OriginalTextBlockAssembler.Anchor anchor =
                new OriginalTextBlockAssembler.Anchor(31L, List.of(301L), "首块内容");
        String legacy = assembler.assemble(anchor, rows, 4000, false);
        String joint = assembler.assembleSources(
                List.of(new OriginalTextBlockAssembler.SourceInput("单文档.docx", anchor, rows)),
                4000, false);
        assertEquals(legacy, joint, "a one-source joint call must not grow a header");
    }

    @Test
    void unanchorableSourcesSkippedAllSkippedYieldsNoBlock() {
        List<Map<String, Object>> rows = List.of(chunk(401, 1, "可用正文"));
        OriginalTextBlockAssembler.SourceInput dead =
                new OriginalTextBlockAssembler.SourceInput("空锚.docx",
                        new OriginalTextBlockAssembler.Anchor(null, List.of(), null), rows);
        OriginalTextBlockAssembler.SourceInput noRows =
                new OriginalTextBlockAssembler.SourceInput("缺块.docx",
                        new OriginalTextBlockAssembler.Anchor(42L, List.of(401L), null), List.of());
        assertEquals("", assembler.assembleSources(List.of(dead, noRows), 4000, false),
                "no anchorable source = inject nothing");
        String kept = assembler.assembleSources(List.of(dead, source("活.docx", 43L, rows)),
                4000, false);
        assertTrue(kept.contains("可用正文") && !kept.contains("空锚.docx"),
                "a dead source never drags the whole section down, and surviving rows keep flowing");
    }

    @Test
    void budgetIsSharedAcrossSourcesWithHonestTruncation() {
        String longA = "甲".repeat(80);
        String longB = "乙".repeat(80);
        String block = assembler.assembleSources(List.of(
                source("A.docx", 51L, List.of(chunk(501, 1, longA))),
                source("B.docx", 52L, List.of(chunk(502, 1, longB)))),
                longA.length() + 60, false);
        assertTrue(block.contains(longA), "earlier source keeps its full body");
        assertTrue(block.contains(OriginalTextBlockAssembler.TRUNCATION_MARK),
                "over-budget tail drops honestly");
        assertTrue(block.indexOf("【文档：B.docx】") < 0
                        || !block.contains(longB),
                "the dropped tail must not keep B's full text");
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            count++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return count;
    }
}
