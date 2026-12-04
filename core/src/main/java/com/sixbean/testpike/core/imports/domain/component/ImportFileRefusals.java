package com.sixbean.testpike.core.imports.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the existing-data import gate: an empty
 * upload, bytes that are not a readable workbook, and a sheet that carries a
 * header row but no data rows.
 *
 * <p>Every sentence names the file, the real cause and the literal entry that
 * repairs it, carries a stable dictionary key, and keeps the English sentence
 * as the fallback for clients that cannot render the key.
 */
public final class ImportFileRefusals {

    private ImportFileRefusals() {
    }

    public static ServiceException emptyFile(String filename) {
        String message = "The uploaded file \"" + filename + "\" is empty and nothing could be read."
                + " Click \"Download template\" in the \"Existing Data Import\" dialog, fill the columns,"
                + " and upload the .xlsx file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("import.file.empty", filename);
    }

    public static ServiceException unreadableWorkbook(String filename) {
        String message = "The uploaded file \"" + filename + "\" is not a readable .xlsx workbook."
                + " Click \"Download template\" in the \"Existing Data Import\" dialog, save it under that"
                + " format, fill the columns and upload it again instead of renaming another file's extension";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("import.file.unreadable", filename);
    }

    public static ServiceException noDataRows(String filename) {
        String message = "The uploaded file \"" + filename + "\" has no data rows (at least 1 row is required"
                + " below the header row). Click \"Download template\" in the \"Existing Data Import\" dialog,"
                + " fill the rows against the column names starting from row 2, and upload it again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("import.file.no_data_rows", filename);
    }
}
