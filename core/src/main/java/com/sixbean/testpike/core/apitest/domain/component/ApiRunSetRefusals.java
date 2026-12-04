package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the collection-run ledger door: launching a
 * whole-collection run, launching a closure run from one request, and reading a
 * ledger that no longer exists.
 *
 * <p>Every sentence names the missing input, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the API test page while
 * that page is still bilingual at the shell level. Keep them in sync when the
 * screens change.
 */
public final class ApiRunSetRefusals {

    /** Page that hosts the interface tree and the collection-run launcher. */
    public static final String API_TEST_ENTRY = "\"API Testing\"";

    /** On-screen button that launches a whole-collection run. */
    public static final String RUN_SET_BUTTON = "\"Run whole collection\"";

    /** On-screen entry that lists run records of a collection. */
    public static final String RUN_HISTORY_ENTRY = "\"Collection run history\"";

    private ApiRunSetRefusals() {
    }

    public static ServiceException collectionRequired() {
        String message = "A collection run needs a target collection - select the collection in "
                + API_TEST_ENTRY + " before launching a run";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.collectionRequired");
    }

    public static ServiceException collectionEmpty() {
        String message = "The collection has no requests, so the run cannot start - add at least one"
                + " request under this collection in " + API_TEST_ENTRY + " and retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.collectionEmpty");
    }

    public static ServiceException closureCollectionRequired() {
        String message = "A closure run needs a target collection - select the collection in "
                + API_TEST_ENTRY + " before launching a run";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.closureCollectionRequired");
    }

    public static ServiceException closureRequestRequired(Long requestId) {
        String shown = requestId == null ? "empty" : String.valueOf(requestId);
        String message = "A closure run needs a target request (submitted requestId=" + shown
                + ") - select a request in " + API_TEST_ENTRY + " and click "
                + "\"Run with prerequisite chain\"";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.closureRequestRequired", shown);
    }

    public static ServiceException modeInvalid(String mode) {
        String shown = mode == null ? "empty" : mode;
        String message = "The interruption mode \"" + shown + "\" is not supported; accepted values are"
                + " STOP_ON_ASSERT_FAIL, CONTINUE_AND_SUMMARY and CHAIN_DEP_ONLY - pick one in the"
                + " \"Interruption mode\" selector of the launch dialog and start the run again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.modeInvalid", shown);
    }

    public static ServiceException snapshotInvalidJson() {
        String message = "The collection-run snapshot is not a valid JSON array - open "
                + API_TEST_ENTRY + " and start the run again (the snapshot is rebuilt automatically"
                + " at launch)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.snapshotInvalidJson");
    }

    public static ServiceException snapshotNotArray() {
        String message = "The collection-run snapshot must be an array with one request snapshot per"
                + " element - open " + API_TEST_ENTRY + " and start the run again (the snapshot is"
                + " rebuilt automatically at launch)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.runSet.err.snapshotNotArray");
    }

    public static ServiceException runSetNotFound(long runSetId) {
        String message = "The collection run record is gone or was cleaned up (run set id= "
                + runSetId + ") - check the remaining records in " + RUN_HISTORY_ENTRY
                + " on the API Testing page";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("apitest.runSet.err.runSetNotFound", runSetId);
    }
}
