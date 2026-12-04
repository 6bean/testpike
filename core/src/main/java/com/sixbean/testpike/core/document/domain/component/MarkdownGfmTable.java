package com.sixbean.testpike.core.document.domain.component;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared GFM pipe-table renderer (single source, reused by the office
 * converters and the later csv channel). Rows are padded to the widest row,
 * cell text keeps its single-line shape (newlines become br tags, pipes are
 * escaped), and the header separator row is always emitted so the chunking
 * contract can recognize the table.
 */
public final class MarkdownGfmTable {

    private MarkdownGfmTable() {
    }

    /** Renders rows as a GFM table block (no trailing newline). */
    public static String render(List<List<String>> rows) {
        int columns = 0;
        for (List<String> row : rows) {
            columns = Math.max(columns, row.size());
        }
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < rows.size(); r++) {
            if (r == 1) {
                out.append(separatorRow(columns)).append('\n');
            }
            out.append(dataRow(rows.get(r), columns)).append('\n');
        }
        return out.toString().stripTrailing();
    }

    /** Normalizes a sparse row to the table width with empty cells. */
    public static List<String> padRow(List<String> row, int columns) {
        List<String> padded = new ArrayList<>(row);
        while (padded.size() < columns) {
            padded.add("");
        }
        return padded;
    }

    private static String dataRow(List<String> row, int columns) {
        StringBuilder line = new StringBuilder("|");
        for (int c = 0; c < columns; c++) {
            String value = c < row.size() ? row.get(c) : "";
            line.append(' ').append(escapeCell(value == null ? "" : value)).append(" |");
        }
        return line.toString();
    }

    private static String separatorRow(int columns) {
        StringBuilder line = new StringBuilder("|");
        for (int c = 0; c < columns; c++) {
            line.append(" --- |");
        }
        return line.toString();
    }

    private static String escapeCell(String value) {
        return value.replace("|", "\\|").replace("\r\n", "<br>").replace("\n", "<br>");
    }
}
