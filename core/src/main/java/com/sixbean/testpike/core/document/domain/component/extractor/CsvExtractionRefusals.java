package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the CSV extraction door: a file without any
 * row and a file that carries only the header row.
 *
 * <p>Both sentences name the defect, quote the on-screen upload entry that
 * repairs it and state the next action. Each refusal carries its stable
 * dictionary key; the English sentence stays as the fallback for clients that
 * cannot render the key.
 */
public final class CsvExtractionRefusals {

    /** Upload entry on the requirement extraction page. */
    public static final String UPLOAD_ENTRY =
            "\"Upload Document\" button on the \"Requirement Extraction\" page";

    private CsvExtractionRefusals() {
    }

    public static ServiceException emptyContent() {
        String message = "The uploaded CSV file has no rows to convert - save the file with content"
                + " and upload it again from the " + UPLOAD_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.extraction.csv_empty");
    }

    public static ServiceException headerOnly() {
        String message = "The CSV file has only a header row and no data row to convert - add at"
                + " least one data row, save the file and upload it again from the " + UPLOAD_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.extraction.csv_header_only");
    }
}
