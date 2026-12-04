package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Perf dataset uploads accept .xlsx next to .csv: the workbook's first
 * sheet flows through the very same header/row validation as csv (single
 * reading source via the document-chain extractor), and malformed or
 * over-budget workbooks get the identical human-readable refusals.
 */
class PerfDatasetXlsxParserTest {

    private final PerfCsvParser parser = new PerfCsvParser();

    private static byte[] workbook(List<List<String>> rows) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = wb.createSheet("pool");
            for (int r = 0; r < rows.size(); r++) {
                XSSFRow row = sheet.createRow(r);
                List<String> cells = rows.get(r);
                for (int c = 0; c < cells.size(); c++) {
                    row.createCell(c).setCellValue(cells.get(c));
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void xlsxSheetRowsValidateLikeCsv() throws Exception {
        byte[] xlsx = workbook(List.of(
                List.of("user_id", "token"),
                List.of("1", "aaa"),
                List.of("2", "bbb")));
        PerfCsvData data = parser.parse(xlsx, 100);
        assertEquals(List.of("user_id", "token"), data.headers());
        assertEquals(2, data.rows().size());
        assertEquals("bbb", data.rows().get(1).get(1));
    }

    @Test
    void xlsxInvalidHeaderReusesTheSameRefusalRules() throws Exception {
        byte[] xlsx = workbook(List.of(
                List.of("user id", "token"),
                List.of("1", "aaa")));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(xlsx, 100));
        assertTrue(ex.getMessage().contains("user id"),
                "refusal names the offending column: " + ex.getMessage());
    }

    @Test
    void xlsxRowBudgetEnforced() throws Exception {
        byte[] xlsx = workbook(List.of(
                List.of("user_id"),
                List.of("1"),
                List.of("2"),
                List.of("3")));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(xlsx, 2));
        assertTrue(ex.getMessage().contains("上限"), "budget refusal wording: " + ex.getMessage());
    }

    @Test
    void csvBehaviourUnchangedAfterXlsxBranch() {
        byte[] csv = "user_id,token\r\n1,aaa\r\n".getBytes(StandardCharsets.UTF_8);
        PerfCsvData data = parser.parse(csv, 100);
        assertEquals(List.of("user_id", "token"), data.headers());
        assertEquals(1, data.rows().size());
    }

    @Test
    void zipBytesThatAreNotAWorkbookRefusedHonestly() {
        // PK header but garbage body: the reader must fail closed with the
        // named entry path, never a silent empty dataset.
        byte[] fake = new byte[]{'P', 'K', 0x03, 0x04, 1, 2, 3, 4, 5, 6, 7, 8};
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(fake, 100));
        assertTrue(ex.getMessage().contains("xlsx") || ex.getMessage().contains("表头"),
                "read failure wording names the door: " + ex.getMessage());
    }
}
