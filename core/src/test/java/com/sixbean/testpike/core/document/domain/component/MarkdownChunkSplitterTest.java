package com.sixbean.testpike.core.document.domain.component;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract family for table/fence atomic chunking (DOCX batch segment A):
 * a pipe table and a fenced code block are indivisible logical units inside a
 * chunk, an over-budget table shards by data rows with a header copy on every
 * shard.
 */
class MarkdownChunkSplitterTest {

    private static MarkdownChunkSplitter splitter() {
        return new MarkdownChunkSplitter();
    }

    private static String headerRow() {
        return "| col-a | col-b | col-c |";
    }

    private static String separatorRow() {
        return "| --- | --- | --- |";
    }

    private static String dataRow(int index) {
        return String.format("| row-%03d | value-%03d | note-%03d |", index, index, index);
    }

    private static String tableBlock(int first, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append(headerRow()).append('\n').append(separatorRow()).append('\n');
        for (int i = first; i < first + count; i++) {
            sb.append(dataRow(i)).append('\n');
        }
        return sb.toString();
    }

    private static List<String> contents(List<ChunkPiece> pieces) {
        return pieces.stream().map(ChunkPiece::content).toList();
    }

    @Test
    void smallTableStaysAtomicInsideOnePiece() {
        String doc = "# Ops\n" + tableBlock(1, 6) + "\nTail sentence.\n";
        List<ChunkPiece> pieces = splitter().split(doc);
        List<String> matched = contents(pieces).stream()
                .filter(c -> c.contains(headerRow())).toList();
        assertEquals(1, matched.size(), "small table must live entirely in exactly one piece");
        for (int i = 1; i <= 6; i++) {
            assertTrue(matched.get(0).contains(dataRow(i)), "missing data row " + i);
        }
    }

    @Test
    void largeTableShardsCarryHeaderCopiesAndContinuationMarkers() {
        String doc = "# Chapter A > Sub\n" + tableBlock(1, 100);
        List<ChunkPiece> pieces = splitter().split(doc);
        List<ChunkPiece> shards = pieces.stream()
                .filter(p -> p.content().startsWith(headerRow())).toList();
        assertFalse(shards.isEmpty());
        assertEquals(pieces.size(), shards.size(), "the document is one table, every piece is a shard");
        int n = shards.size();
        List<String> recovered = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String[] lines = shards.get(i).content().split("\n");
            assertEquals(headerRow(), lines[0], "shard " + i + " must start with the header copy");
            assertEquals(separatorRow(), lines[1], "shard " + i + " must carry the separator copy");
            if (i < n - 1) {
                assertEquals("（表格续 " + (i + 1) + "/" + n + "）", lines[lines.length - 1],
                        "shard " + i + " must end with the continuation marker");
                recovered.addAll(List.of(lines).subList(2, lines.length - 1));
            } else {
                assertFalse(lines[lines.length - 1].contains("表格续"),
                        "the last shard must not claim a continuation");
                recovered.addAll(List.of(lines).subList(2, lines.length));
            }
            assertEquals("Chapter A > Sub", shards.get(i).chapter(), "chapter chain must survive sharding");
        }
        List<String> expected = new ArrayList<>();
        for (int i = 1; i <= 100; i++) {
            expected.add(dataRow(i));
        }
        assertEquals(expected, recovered, "rows must appear exactly once, in document order");
    }

    @Test
    void oversizedTableRowIsKeptWholeInsteadOfCutMidRow() {
        String wideRow = "| " + "long-".repeat(200) + " |";
        String doc = tableBlock(1, 2) + wideRow + "\n" + dataRow(999);
        List<ChunkPiece> pieces = splitter().split(doc);
        assertTrue(contents(pieces).stream().anyMatch(c -> c.contains(wideRow)),
                "a row wider than the budget stays whole — a table row is the minimum indivisible unit");
    }

    @Test
    void fencedCodeBlockStaysAtomicAndItsInnerLinesDoNotBreakChapters() {
        StringBuilder fence = new StringBuilder("```java\n");
        for (int i = 0; i < 40; i++) {
            fence.append("// code line ").append(i).append(" padding\n");
        }
        fence.append("# this looks like a heading but is code\n");
        fence.append("```\n");
        String doc = "# Sec\n" + fence + "After fence.\n";
        List<ChunkPiece> pieces = splitter().split(doc);
        List<String> withFence = contents(pieces).stream()
                .filter(c -> c.contains("```java")).toList();
        assertEquals(1, withFence.size(), "fence body must never be split across pieces");
        assertTrue(withFence.get(0).contains("```"), "closing fence stays with the block");
        assertTrue(withFence.get(0).contains("# this looks like a heading"),
                "heading-lookalike inside a fence stays as code content");
    }

    @Test
    void unclosedFenceRunsToDocumentEndAsOneUnit() {
        StringBuilder fence = new StringBuilder("```text\n");
        for (int i = 0; i < 40; i++) {
            fence.append("tail line ").append(i).append(" xx\n");
        }
        List<ChunkPiece> pieces = splitter().split(fence.toString());
        assertEquals(1, pieces.size(), "an unclosed fence still must not be cut mid-row");
        assertTrue(pieces.get(0).content().startsWith("```text"));
        assertTrue(pieces.get(0).content().contains("tail line 39"));
    }
    @Test
    void tableUnitsDoNotContinueAcrossBlankLines() {
        String doc = tableBlock(1, 3) + "\n" + tableBlock(500, 40);
        List<ChunkPiece> pieces = splitter().split(doc);
        List<ChunkPiece> bigShards = pieces.stream()
                .filter(p -> !p.content().contains(dataRow(1))).toList();
        assertTrue(bigShards.size() >= 2, "the second table alone exceeds the budget and must shard");
        assertTrue(bigShards.stream().allMatch(p -> p.content().startsWith(headerRow())),
                "every shard of the second table carries its own header copy");
        assertTrue(bigShards.stream().noneMatch(p -> p.content().contains(dataRow(2))),
                "the first table stops at the blank line and never rides into the second table's shards");
        String all = bigShards.stream().map(ChunkPiece::content).reduce("", (a, b) -> a + "\n" + b);
        assertTrue(all.contains(dataRow(500)) && all.contains(dataRow(539)),
                "all rows of the second table survive the sharding");
    }

    @Test
    void blankAndNullInputStayEmpty() {
        assertTrue(splitter().split(null).isEmpty());
        assertTrue(splitter().split("   \n\n").isEmpty());
    }
}
