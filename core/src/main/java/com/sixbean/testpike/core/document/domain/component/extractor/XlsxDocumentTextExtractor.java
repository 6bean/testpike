package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.document.domain.component.MarkdownGfmTable;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Excel .xlsx to markdown converter: every sheet renders as a
 * "## Sheet:name" heading plus one GFM table through the shared renderer, so
 * the header-repetition contract works unchanged. Formula cells are read
 * from the cached result stored in the file — the converter never starts a
 * FormulaEvaluator (external environment dependency, refused by ruling).
 * Merged regions duplicate the anchor value into every covered cell so each
 * row stays anchorable, and fully blank rows are dropped.
 */
@Component
public class XlsxDocumentTextExtractor implements DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(XlsxDocumentTextExtractor.class);

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_XLSX;
    }

    @Override
    public String extract(byte[] content) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                XSSFSheet sheet = workbook.getSheetAt(i);
                out.append("## Sheet:").append(sheet.getSheetName()).append('\n');
                String table = renderSheet(sheet);
                if (!table.isEmpty()) {
                    out.append(table).append('\n');
                }
            }
            return out.toString();
        }
    }

    private String renderSheet(XSSFSheet sheet) {
        List<List<String>> dataRows = sheetRows(sheet);
        return dataRows.isEmpty() ? "" : MarkdownGfmTable.render(dataRows);
    }

    /**
     * Row-set view of one workbook sheet (merged regions resolved, blank rows
     * dropped, columns padded to a common width). Shared by the document
     * chain and the perf dataset xlsx door so a single Excel reading
     * implementation serves both (no second reader).
     */
    public List<List<String>> readSheetRows(byte[] content, int sheetIndex) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            if (sheetIndex < 0 || sheetIndex >= workbook.getNumberOfSheets()) {
                return List.of();
            }
            return sheetRows(workbook.getSheetAt(sheetIndex));
        }
    }

    private List<List<String>> sheetRows(XSSFSheet sheet) {
        List<List<String>> grid = new ArrayList<>();
        int width = 0;
        for (int r = 0; r <= sheet.getLastRowNum(); r++) {
            XSSFRow row = sheet.getRow(r);
            List<String> cells = new ArrayList<>();
            if (row != null) {
                for (int c = 0; c < row.getLastCellNum(); c++) {
                    cells.add(cellValue(row.getCell(c)));
                }
            }
            grid.add(cells);
            width = Math.max(width, cells.size());
        }
        applyMergedRegions(sheet, grid, width);
        List<List<String>> dataRows = new ArrayList<>();
        for (List<String> row : grid) {
            List<String> padded = MarkdownGfmTable.padRow(row, width);
            boolean blank = padded.stream().allMatch(v -> v == null || v.isBlank());
            if (!blank) {
                dataRows.add(padded);
            }
        }
        return dataRows;
    }

    /** Copies the anchor value of every merged region across the covered cells. */
    private static void applyMergedRegions(XSSFSheet sheet, List<List<String>> grid, int width) {
        for (int m = 0; m < sheet.getNumMergedRegions(); m++) {
            CellRangeAddress region = sheet.getMergedRegion(m);
            String anchor = valueAt(grid, region.getFirstRow(), region.getFirstColumn(), width);
            for (int r = region.getFirstRow(); r <= region.getLastRow(); r++) {
                for (int c = region.getFirstColumn(); c <= region.getLastColumn(); c++) {
                    putAt(grid, r, c, anchor, width);
                }
            }
        }
    }

    private static String valueAt(List<List<String>> grid, int row, int col, int width) {
        while (grid.size() <= row) {
            grid.add(new ArrayList<>());
        }
        return col < grid.get(row).size() ? grid.get(row).get(col) : "";
    }

    private static void putAt(List<List<String>> grid, int row, int col, String value, int width) {
        while (grid.size() <= row) {
            grid.add(new ArrayList<>());
        }
        List<String> cells = grid.get(row);
        while (cells.size() <= col) {
            cells.add("");
        }
        cells.set(col, value);
    }

    private static String cellValue(XSSFCell cell) {
        if (cell == null) {
            return "";
        }
        try {
            CellType type = cell.getCellType();
            if (type == CellType.FORMULA) {
                // Reading the cached result, never evaluating: the getters
                // below return exactly what the saved file stores.
                type = cell.getCachedFormulaResultType();
                if (type == CellType.FORMULA) {
                    return "";
                }
            }
            return switch (type) {
                case STRING -> cell.getStringCellValue();
                case NUMERIC -> formatNumber(cell.getNumericCellValue());
                case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
                default -> "";
            };
        } catch (Exception e) {
            log.warn("xlsx cell at row {} column {} unreadable, kept empty",
                    cell.getRowIndex(), cell.getColumnIndex(), e);
            return "";
        }
    }

    /** Integral values lose the trailing .0 so markdown tables stay readable. */
    private static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
