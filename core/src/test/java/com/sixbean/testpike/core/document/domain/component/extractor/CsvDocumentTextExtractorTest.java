package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Csv extractor contract: rows are parsed with the shared RFC4180 reader
 * (the same single source the perf dataset channel uses) and rendered as a
 * GFM pipe table through MarkdownGfmTable, so table-atomic chunking sees a
 * proper header separator row. Degenerate inputs are refused honestly with
 * the document-chain entrance named, never silently swallowed.
 */
class CsvDocumentTextExtractorTest {

    private final CsvDocumentTextExtractor extractor = new CsvDocumentTextExtractor();

    private byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void fileTypeMatchesTheCatalogToken() {
        assertEquals(DocumentFileTypes.TYPE_CSV, extractor.fileType());
    }

    @Test
    void rendersQuotedCsvAsGfmTableWithSeparatorRow() {
        String md = extractor.extract(utf8("name,note\r\nplain,\"has, comma\"\r\n"));
        String[] lines = md.split("\n", -1);
        assertEquals(3, lines.length, "header + separator + one data row, got: " + md);
        assertEquals("| name | note |", lines[0]);
        assertEquals("| --- | --- |", lines[1]);
        assertTrue(lines[2].contains("has, comma"), "comma stays literal inside a cell: " + md);
    }

    @Test
    void stripsBomAndKeepsMultilineQuotedCells() {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = utf8("q,a\r\n\"line1\nline2\",2\r\n");
        byte[] withBom = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, withBom, 0, bom.length);
        System.arraycopy(body, 0, withBom, bom.length, body.length);
        String md = extractor.extract(withBom);
        assertTrue(md.startsWith("| q | a |"), "BOM must not leak into the header row: " + md);
        assertTrue(md.contains("<br>"), "embedded newline renders as br per the shared renderer: " + md);
    }

    @Test
    void refusesUnclosedQuoteNamingTheLineAndDocumentEntrance() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> extractor.extract(utf8("a,b\nc,\"d\n")));
        assertTrue(refused.getMessage().contains("未闭合"), "names the quote defect: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("上传文档"), "points at the document-chain entrance: " + refused.getMessage());
    }

    @Test
    void refusesEmptyAndHeaderOnlyFilesWithGuidance() {
        ServiceException empty = assertThrows(ServiceException.class,
                () -> extractor.extract(utf8("")));
        assertEquals("document.extraction.csv_empty", empty.getMessageKey());
        assertTrue(empty.getMessage().contains("Upload Document"),
                "empty file refusal must quote the upload entry: " + empty.getMessage());

        ServiceException headerOnly = assertThrows(ServiceException.class,
                () -> extractor.extract(utf8("name,note\n")));
        assertEquals("document.extraction.csv_header_only", headerOnly.getMessageKey());
        assertTrue(headerOnly.getMessage().contains("data row"),
                "header-only refusal must name the missing data row: " + headerOnly.getMessage());
    }
}
