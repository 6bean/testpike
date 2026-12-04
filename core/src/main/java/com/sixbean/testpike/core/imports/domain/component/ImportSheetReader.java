package com.sixbean.testpike.core.imports.domain.component;

import com.alibaba.excel.EasyExcel;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Reads the first sheet of an uploaded workbook for the existing-data import
 * gate: rejects an empty upload, bytes that are not a readable workbook, and a
 * sheet without any data row below the header, then hands every non-blank row
 * to the caller together with its 1-based sheet row number.
 *
 * <p>Both import parsers consume this single source, so the row shaping and the
 * refusal wording stay identical across the case and requirement imports.
 */
public final class ImportSheetReader {

    private static final String UNNAMED_FILE = "未命名文件";

    private ImportSheetReader() {
    }

    public static List<Map<Integer, String>> readRows(byte[] file, String fileName) {
        String name = fileName == null || fileName.isBlank() ? UNNAMED_FILE : fileName;
        if (file == null || file.length == 0) {
            throw ImportFileRefusals.emptyFile(name);
        }
        List<Map<Integer, String>> data;
        try {
            data = EasyExcel.read(new ByteArrayInputStream(file)).headRowNumber(1).sheet().doReadSync();
        } catch (Exception e) {
            throw ImportFileRefusals.unreadableWorkbook(name);
        }
        boolean hasRow = false;
        for (Map<Integer, String> line : data) {
            if (line != null && !line.isEmpty()) {
                hasRow = true;
                break;
            }
        }
        if (!hasRow) {
            throw ImportFileRefusals.noDataRows(name);
        }
        return data;
    }

    public static <T> List<T> collect(List<Map<Integer, String>> data,
                                      BiFunction<Integer, Map<Integer, String>, T> rowMapper) {
        List<T> rows = new ArrayList<>();
        for (int i = 0; i < data.size(); i++) {
            Map<Integer, String> line = data.get(i);
            if (line == null || line.isEmpty()) {
                continue;
            }
            rows.add(rowMapper.apply(i + 2, line));
        }
        return rows;
    }
}
