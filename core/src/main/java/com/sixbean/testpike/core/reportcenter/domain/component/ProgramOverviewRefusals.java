package com.sixbean.testpike.core.reportcenter.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the program quality overview: a program id
 * that is not a positive integer, an inverted statistical window and a window
 * bound that is not ISO date-time text.
 *
 * <p>Every sentence echoes the offending value, quotes the on-screen entry that
 * repairs it and states the next step. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class ProgramOverviewRefusals {

    private static final String OVERVIEW_PAGE = "\"Program Quality Overview\"";

    private ProgramOverviewRefusals() {
    }

    public static ServiceException programIdInvalid(long programId) {
        String message = "Program set id must be a positive integer (received " + programId + ") - pick a"
                + " program set in the program set switcher at the top, then click \"Refresh\" on the "
                + OVERVIEW_PAGE + " page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("program.overview.id_invalid", String.valueOf(programId));
    }

    public static ServiceException periodInverted(Object from, Object to) {
        String message = "Period start must be earlier than period end (current " + from + " ~ " + to + ") -"
                + " click \"Statistical window\" on the " + OVERVIEW_PAGE + " page, set \"Start date\""
                + " earlier than \"End date\" and click \"Search\" again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("program.overview.period_inverted", String.valueOf(from), String.valueOf(to));
    }

    public static ServiceException periodInvalid(String label, String raw, String param) {
        String message = label + " format is invalid: " + raw + " - enter an ISO date-time (for example"
                + " 2026-10-01T00:00) in the \"Statistical window\" on the " + OVERVIEW_PAGE + " page, or"
                + " select the dates again (API parameter " + param + ")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("program.overview.period_invalid", label, raw, param);
    }
}
