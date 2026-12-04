package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.component.CsvRowReader;
import com.sixbean.testpike.core.document.domain.component.extractor.XlsxDocumentTextExtractor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * RFC4180 CSV reader for perf dataset uploads .
 * <p>One parser for the whole feature: upload validation and read-back preview
 * both go through here so a file accepted once can never fail to be previewed
 * later (single source, no second dialect). Handles UTF-8 BOM, LF/CRLF/CR
 * terminators, quoted cells with embedded commas/newlines and doubled-quote
 * escaping.
 * <p>Domain guards applied at parse time with human-readable refusals: header
 * present with safe identifier column names (they double as {{VAR}} names in
 * scenario steps), no duplicated columns case-insensitively, every data row
 * exactly as wide as the header, at least one data row, and a live row budget
 * passed in by the caller (K8 hot-updatable — the parser hardcodes no limit).
 */
@Component
public class PerfCsvParser {

    /** Entrance guidance for the shared reader's unclosed-quote refusal.
     *  Perf keeps its own path wording here; the reader never copies it. */
    private static final String CSV_QUOTE_GUIDE =
            "（入口：「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」；单元格内的引号写成两个双引号）";

    private final XlsxDocumentTextExtractor xlsxReader;

    public PerfCsvParser() {
        this(new XlsxDocumentTextExtractor());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PerfCsvParser(XlsxDocumentTextExtractor xlsxReader) {
        this.xlsxReader = xlsxReader;
    }

    /** Column names reused as variable slots: identifier-shaped, ASCII-safe. */
    private static final Pattern COLUMN_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    /**
     * Parse and validate one CSV document.
     *
     * @param content raw file bytes (UTF-8, BOM tolerated)
     * @param maxRows row budget for data rows (&lt;1 clamps to 1; pass
     *                Integer.MAX_VALUE on read-back paths where the budget was
     *                already enforced at upload time)
     * @return validated header + data rows
     * @throws ServiceException naming the offending column/line so the uploader can fix it
     */
    public PerfCsvData parse(byte[] content, int maxRows) {
        if (content == null) {
            throw new ServiceException("CSV 文件内容不能为空；请在「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」重新选择非空 CSV 文件", BizErrorCode.VALIDATION_ERROR) // no-cjk-keep: fallback message
                .withMessageKey("perf.csv.content_empty");
        }
        List<List<String>> lines;
        if (isZipContainer(content)) {
            // xlsx datasets reuse the document chain's single Excel reader and
            // then flow through the identical column/row validation below.
            try {
                lines = xlsxReader.readSheetRows(content, 0);
            } catch (Exception e) {
                throw new ServiceException("Excel 数据集读取失败：请确认该 .xlsx 文件能正常打开"
                        + "且第一个工作表含表头行；或在「压测工作台」场景向导「数据池（CSV 数据集）」"
                        + "改传 CSV 文件重新上传", BizErrorCode.VALIDATION_ERROR) // no-cjk-keep: fallback message
                            .withMessageKey("perf.csv.excel_unreadable");
            }
        } else {
            lines = CsvRowReader.read(new String(
                    CsvRowReader.stripBom(content), StandardCharsets.UTF_8), CSV_QUOTE_GUIDE);
        }
        if (lines.isEmpty()) {
            throw new ServiceException("CSV 文件缺少表头行：第一行必须是列名；请修正后在「压测工作台」场景向导「数据池（CSV 数据集）」处点「上传数据集 CSV」重新上传", BizErrorCode.VALIDATION_ERROR) // no-cjk-keep: fallback message
                .withMessageKey("perf.csv.header_missing");
        }
        List<String> columns = validateHeader(lines.get(0));
        List<List<String>> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            List<String> row = lines.get(i);
            if (row.size() != columns.size()) {
                throw new ServiceException("CSV 数据第 " + i + " 行有 " + row.size()
                        + " 列，与表头 " + columns.size() + " 列不符（文件第 " + (i + 1)
                        + " 行），请核对引号与逗号；每行列数须与表头一致，单元格内的逗号/换行用双引号包裹（入口：「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」）", BizErrorCode.VALIDATION_ERROR) // no-cjk-keep: fallback message
                            .withMessageKey("perf.csv.row_width_mismatch", i, row.size(), columns.size(), i + 1);
            }
            rows.add(row);
        }
        if (rows.isEmpty()) {
            throw new ServiceException("CSV 只有表头没有数据行：至少需要一行测试数据；请修正后在「压测工作台」场景向导「数据池（CSV 数据集）」处点「上传数据集 CSV」重新上传",
                    BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("perf.csv.rows_missing");
        }
        int budget = Math.max(maxRows, 1);
        if (rows.size() > budget) {
            throw new ServiceException("CSV 数据行数 " + rows.size() + " 超过数据集行数上限 " + budget
                    + " 行，请拆分文件或调整系统配置 perf.dataset.max-rows",
                    BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("perf.csv.row_budget_exceeded", rows.size(), budget);
        }
        return new PerfCsvData(columns, rows);
    }

    /** ZIP container signature = OOXML workbook (xlsx), not a csv text file. */
    private static boolean isZipContainer(byte[] b) {
        return b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 0x03 && b[3] == 0x04;
    }

    /** Header shape check: non-empty cells, safe identifiers, case-insensitive uniqueness. */
    private List<String> validateHeader(List<String> rawHeader) {
        List<String> columns = new ArrayList<>(rawHeader.size());
        Set<String> seen = new LinkedHashSet<>();
        for (String cell : rawHeader) {
            String name = cell.trim();
            if (name.isEmpty()) {
                throw new ServiceException("CSV 表头存在空列名，请为每一列填写名称（列名将用作步骤变量名；入口：「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」）",
                        BizErrorCode.VALIDATION_ERROR)
                            .withMessageKey("perf.csv.column_name_empty");
            }
            if (!COLUMN_NAME.matcher(name).matches()) {
                throw new ServiceException("CSV 列名「" + name + "」不合法：只允许字母/数字/下划线，"
                        + "且不能以数字开头（列名将用作步骤变量名）；请改成合法写法后重新上传（示例：user_id、orderNo；入口：「压测工作台」场景向导「数据池（CSV 数据集）」）", BizErrorCode.VALIDATION_ERROR) // no-cjk-keep: fallback message
                            .withMessageKey("perf.csv.column_name_invalid", name);
            }
            if (!seen.add(name.toLowerCase())) {
                throw new ServiceException("CSV 表头列名「" + name + "」重复，数据集内列名必须唯一；请把重复列改成不同名称（示例：amount 与 amount_cny）后在「压测工作台」场景向导「数据池（CSV 数据集）」→「上传数据集 CSV」重新上传",
                        BizErrorCode.VALIDATION_ERROR)
                            .withMessageKey("perf.csv.column_name_duplicate", name);
            }
            columns.add(name);
        }
        return columns;
    }

}
