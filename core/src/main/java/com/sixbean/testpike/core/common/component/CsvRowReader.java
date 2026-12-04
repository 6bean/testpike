package com.sixbean.testpike.core.common.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared RFC4180 CSV row reader (single source, R40). One state machine
 * serves every csv consumer in the product: the perf dataset channel and
 * the document-chain csv-to-table extractor both delegate here so a file
 * accepted by one path can never be misread by the other. Handles
 * LF/CRLF/CR terminators, quoted cells with embedded commas/newlines and
 * doubled-quote escaping; trailing blank lines never mint a ghost row; an
 * unclosed quote is refused with its line number plus the caller-supplied
 * entrance guidance (each domain points at its own screen, never a copy
 * of another domain's path wording).
 */
public final class CsvRowReader {

    private CsvRowReader() {
    }

    /**
     * Parse text into physical rows. The guide suffix is appended verbatim
     * to the unclosed-quote refusal so each calling domain keeps naming its
     * own entrance and cell-escaping hint.
     */
    public static List<List<String>> read(String text, String quoteGuide) {
        List<List<String>> result = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        boolean rowHasContent = false;
        int lineNo = 1;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '\"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\"') {
                        cell.append('\"');
                        i += 2;
                        continue;
                    }
                    inQuotes = false;
                    i++;
                    continue;
                }
                if (c == '\n') {
                    lineNo++;
                }
                cell.append(c);
                i++;
                continue;
            }
            if (c == '\"') {
                inQuotes = true;
                rowHasContent = true;
                i++;
                continue;
            }
            if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
                rowHasContent = true;
                i++;
                continue;
            }
            if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                if (rowHasContent || cell.length() > 0 || !row.isEmpty()) {
                    row.add(cell.toString());
                    result.add(new ArrayList<>(row));
                }
                row = new ArrayList<>();
                cell.setLength(0);
                rowHasContent = false;
                lineNo++;
                i++;
                continue;
            }
            cell.append(c);
            rowHasContent = true;
            i++;
        }
        if (inQuotes) {
            throw new ServiceException("CSV 第 " + lineNo + " 行附近有未闭合的双引号，请检查引号配对" // error-guidance-keep: the fix path travels in the quoteGuide argument; every production call site passes a literal entry path pointing at the document upload door (see CsvDocumentTextExtractor's guide).
                    + quoteGuide, BizErrorCode.VALIDATION_ERROR).withMessageKey("common.csv.unclosed_quote", lineNo); // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
        }
        if (rowHasContent || cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            result.add(new ArrayList<>(row));
        }
        return result;
    }

    /**
     * Drop a leading UTF-8 BOM before decoding (Excel re-saves CSVs with a
     * leading BOM; the document chain must never carry U+FEFF downstream).
     * Null input is refused by the caller's own empty-file guidance, so this
     * helper never invents a refusal wording of its own.
     */
    public static byte[] stripBom(byte[] content) {
        if (content != null && content.length >= 3 && (content[0] & 0xFF) == 0xEF
                && (content[1] & 0xFF) == 0xBB && (content[2] & 0xFF) == 0xBF) {
            byte[] rest = new byte[content.length - 3];
            System.arraycopy(content, 3, rest, 0, rest.length);
            return rest;
        }
        return content;
    }
}
