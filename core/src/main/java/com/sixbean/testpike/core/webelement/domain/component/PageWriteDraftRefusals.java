package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for turning a page-write risk record into a
 * case draft: a missing project, an unknown record, a record without failed
 * requests and a failure index outside the recorded range.
 *
 * <p>Every sentence names the offending value and the literal entry that
 * repairs it, carries a stable dictionary key plus positional values, and keeps
 * the English sentence as the fallback for clients that cannot render the key.
 */
public final class PageWriteDraftRefusals {

    private PageWriteDraftRefusals() {
    }

    public static ServiceException projectMissing() {
        String message = "The case draft was refused: no project in context (projectId is empty)."
                + " Pick a project in the header project picker (the project picker in the top bar),"
                + " then retry from the page-write risk record";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.page_write.project_missing");
    }

    public static ServiceException profileNotFound(long profileId) {
        String message = "Page-write risk record " + profileId + " was not found in the current"
                + " project (it may have been removed by retention). Reopen the page-write risk"
                + " list (the page-write risk list) and retry from a row that still exists, or run"
                + " a new site survey to create a fresh record";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.page_write.profile_not_found", profileId);
    }

    public static ServiceException noFailures(long profileId) {
        String message = "Risk record " + profileId + " holds no failed request, so there is no"
                + " draft to build. Expand \"Interface health\" on that page and check the failed"
                + " requests (the page-write risk list), then run the survey again from the site"
                + " profile row";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.page_write.no_failures", profileId);
    }

    public static ServiceException failureIndexOutOfRange(int failureIndex, int size) {
        String message = "The failure index " + failureIndex + " is out of range (this record holds "
                + size + " failed requests, valid indexes start at 0). Reopen the page-write risk"
                + " list (the page-write risk list) and retry from the target failure row under"
                + " \"Interface health\"";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.page_write.failure_index_out_of_range", failureIndex, size);
    }
}
