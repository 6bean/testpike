package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the user import parser: an empty file, a
 * file whose format is not the template export and a sheet with no data rows.
 *
 * <p>Every sentence names the received file name and the literal entry that
 * repairs it, carries a stable dictionary key plus positional values, and keeps
 * the English sentence as the fallback for clients that cannot render the key.
 */
public final class UserImportRefusals {

    private UserImportRefusals() {
    }

    public static ServiceException fileEmpty(String fileName) {
        String message = "The import file is empty (file: " + fileName + "). Click \"Download"
                + " template\" on the user management page (the user management page), fill it in,"
                + " then choose the file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("user.import.file_empty", fileName);
    }

    public static ServiceException formatInvalid(String fileName) {
        String message = "Wrong file format (file: " + fileName + "). Choose the .xlsx or .csv file"
                + " generated from \"Download template\" instead of renaming the extension of"
                + " another file (the user management page)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("user.import.format_invalid", fileName);
    }

    public static ServiceException noDataRows(String fileName) {
        String message = "The import file has no data rows (at least 1 required, current file: "
                + fileName + "). Row 1 is the header, so fill user data from row 2 following"
                + " \"Download template\", then choose the file again (the user management page)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("user.import.no_data_rows", fileName);
    }
}
