package com.sixbean.testpike.core.common.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared csv reader contract (the single source behind the perf dataset
 * channel and the document-chain csv extractor): quoted cells keep commas
 * and newlines, terminators are LF/CRLF/CR neutral, a trailing newline
 * never mints a ghost row, and the unclosed-quote refusal keeps the exact
 * legacy perf wording when called with the perf entrance guide.
 */
class CsvRowReaderTest {

    private static final String PERF_GUIDE =
            "（入口：「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」；单元格内的引号写成两个双引号）";

    @Test
    void parsesQuotedCellsAndTerminatorShapes() {
        List<List<String>> rows = CsvRowReader.read(
                "a,\"b,c\"\r\n\"x\ny\",2\n", PERF_GUIDE);
        assertEquals(2, rows.size());
        assertEquals(List.of("a", "b,c"), rows.get(0));
        assertEquals(List.of("x\ny", "2"), rows.get(1));
    }

    @Test
    void doubledQuotesBecomeLiteralAndTrailingBlankNeverGhostRows() {
        List<List<String>> rows = CsvRowReader.read("h\nd1,\"say \"\"hi\"\"\"\n\n", PERF_GUIDE);
        assertEquals(2, rows.size());
        assertEquals("say \"hi\"", rows.get(1).get(1));
    }

    @Test
    void unclosedQuoteKeepsTheLegacyPerfWordingLineAndAll() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> CsvRowReader.read("a,b\nc,\"d\n", PERF_GUIDE));
        assertTrue(refused.getMessage().startsWith("CSV 第 "),
                "names the offending line: " + refused.getMessage());
        assertTrue(refused.getMessage().endsWith(PERF_GUIDE),
                "caller guide appended verbatim: " + refused.getMessage());
    }

    @Test
    void stripsLeadingBomOnly() {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = {'x'};
        byte[] withBom = {bom[0], bom[1], bom[2], 'x'};
        assertEquals(1, CsvRowReader.stripBom(withBom).length);
        assertEquals(1, CsvRowReader.stripBom(body).length);
        assertEquals(null, CsvRowReader.stripBom(null));
    }
}
