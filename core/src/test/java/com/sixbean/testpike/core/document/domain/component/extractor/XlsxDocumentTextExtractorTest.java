package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the xlsx converter: every sheet becomes a
 * "## Sheet:name" heading plus one GFM table, formula cells render their
 * cached value (the converter never evaluates formulas against an external
 * environment), merged regions duplicate the anchor value so every cell
 * stays anchorable, and fully blank rows are dropped.
 */
class XlsxDocumentTextExtractorTest {

    private final XlsxDocumentTextExtractor extractor = new XlsxDocumentTextExtractor();

    @Test
    void consumesTheXlsxFileTypeKey() {
        assertEquals(DocumentFileTypes.TYPE_XLSX, extractor.fileType());
    }

    @Test
    void rendersEverySheetAsHeadingPlusGfmTableInWorkbookOrder() throws IOException {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            XSSFSheet orders = wb.createSheet("订单表");
            writeRow(orders.createRow(0), "单号", "金额");
            writeRow(orders.createRow(1), "A-1", "12");
            XSSFSheet users = wb.createSheet("Users");
            writeRow(users.createRow(0), "name", "age");
            writeRow(users.createRow(1), "boa", "30");
            bytes = toBytes(wb);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("## Sheet:订单表"), "sheet heading emitted: " + out);
        assertTrue(out.contains("## Sheet:Users"), "second sheet heading: " + out);
        assertTrue(out.indexOf("## Sheet:订单表") < out.indexOf("## Sheet:Users"),
                "workbook order preserved");
        assertTrue(out.contains("| 单号 | 金额 |"), "header row rendered: " + out);
        assertTrue(out.contains("| --- | --- |"), "separator row rendered");
        assertTrue(out.contains("| A-1 | 12 |"), "data row rendered");
    }

    @Test
    void formulaCellsRenderCachedValueWithoutEvaluation() throws IOException {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            XSSFSheet sheet = wb.createSheet("S");
            XSSFRow row = sheet.createRow(0);
            row.createCell(0).setCellValue(1);
            row.createCell(1).setCellValue(2);
            XSSFCell formula = row.createCell(2);
            formula.setCellFormula("A1+B1");
            // Bake the cached result into the saved bytes; this is the
            // fixture side, the production converter must not do this.
            XSSFFormulaEvaluator.evaluateAllFormulaCells(wb);
            bytes = toBytes(wb);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("| 1 | 2 | 3 |"), "cached 3 rendered: " + out);
        assertTrue(!out.contains("A1+B1"), "formula text never leaks into markdown");
    }

    @Test
    void mergedRegionDuplicatesTheAnchorValue() throws IOException {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            XSSFSheet sheet = wb.createSheet("S");
            writeRow(sheet.createRow(0), "合计", "合计2");
            writeRow(sheet.createRow(1), "A", "B");
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 1));
            bytes = toBytes(wb);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("| 合计 | 合计 |"), "anchor value copied across span: " + out);
    }

    @Test
    void fullyBlankRowsAreDropped() throws IOException {
        byte[] bytes;
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            XSSFSheet sheet = wb.createSheet("S");
            writeRow(sheet.createRow(0), "列一", "列二");
            writeRow(sheet.createRow(1), "a", "b");
            sheet.createRow(2).createCell(0).setCellValue("");
            writeRow(sheet.createRow(3), "c", "d");
            bytes = toBytes(wb);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("| a | b |") && out.contains("| c | d |"),
                "data rows kept: " + out);
        assertTrue(!out.contains("|  |  |"), "blank row dropped: " + out);
    }

    private static void writeRow(XSSFRow row, String... values) {
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }

    private static byte[] toBytes(XSSFWorkbook wb) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        wb.write(bos);
        wb.close();
        return bos.toByteArray();
    }

    /** Sanity: the fixtures above really are OOXML packages, not OLE2. */
    @Test
    void fixturesStartWithZipMagic() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            wb.createSheet("S").createRow(0).createCell(0).setCellValue("x");
            byte[] bytes = toBytes(wb);
            assertEquals('P', bytes[0]);
            assertEquals('K', bytes[1]);
            assertTrue(new ByteArrayInputStream(bytes).available() > 0);
        }
    }
}
