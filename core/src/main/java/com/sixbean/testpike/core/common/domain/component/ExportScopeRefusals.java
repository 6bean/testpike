package com.sixbean.testpike.core.common.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the batch export scope: no scope at all,
 * both scopes at once, and a selection above the per-request limit.
 *
 * <p>The three sentences were previously inlined in the shared validator; they
 * now carry stable dictionary keys with the positional values the sentence
 * interpolates, and keep the English sentence as the fallback.
 */
public final class ExportScopeRefusals {

    private ExportScopeRefusals() {
    }

    public static ServiceException scopeRequired() {
        String message = "Select an export scope: tick rows in the list and use \"Export selected (N)\","
                + " or set at least one filter condition and click \"Export\" to export by filter"
                + " (currently neither rows nor filter conditions are provided)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("common.export.scope_required");
    }

    public static ServiceException scopeExclusive(int selectedRows) {
        String message = "Selected export and filtered export are mutually exclusive and cannot be"
                + " submitted together (" + selectedRows + " rows are selected and filter conditions"
                + " are set). To export the selection, untick the selection column; to export by"
                + " filter, clear the selection first and submit the filter conditions";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("common.export.scope_exclusive", selectedRows);
    }

    public static ServiceException idsOverLimit(int limit, int submitted) {
        String message = "Selected export accepts at most " + limit + " rows per request ("
                + submitted + " submitted). Reduce the selection, or clear it and set filter"
                + " conditions to export by filter";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("common.export.ids_over_limit", limit, submitted);
    }
}
