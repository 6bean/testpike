package com.sixbean.testpike.core.plans.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the conversation-launched rehearsal gate:
 * the conversation execution master switch, the rehearsal run sub switch, an
 * empty launch project whitelist and a project outside that whitelist.
 *
 * <p>Every sentence names the offending value (its configuration key or the
 * project id), quotes the on-screen entry that repairs it and states what stays
 * blocked while the facet is closed. Each refusal carries its stable dictionary
 * key plus positional values; the English sentence stays as the fallback for
 * clients that cannot render the key.
 */
public final class RehearsalRefusals {

    /** Settings surface quoted by every repair path. */
    private static final String SETTINGS_ENTRY = "\"System settings\"";

    private RehearsalRefusals() {
    }

    public static ServiceException masterSwitchOff(String key) {
        String message = "The rehearsal batch did not start: the conversation execution master"
                + " switch " + key + " is off - open " + SETTINGS_ENTRY + ", switch that"
                + " parameter on and retry from the chat receipt card (while it is off the batch"
                + " keeps its current state and never enters the run queue)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.rehearsal.master_switch_off", key);
    }

    public static ServiceException subSwitchOff(String key) {
        String message = "The rehearsal batch did not start: the rehearsal run switch " + key
                + " is off (factory default) - open " + SETTINGS_ENTRY + ", switch it on and"
                + " retry (the rehearsal draft can still be created and confirmed, but the"
                + " batch does not start)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.rehearsal.sub_switch_off", key);
    }

    public static ServiceException whitelistEmpty(String key) {
        String message = "The rehearsal batch did not start: the launch project whitelist " + key
                + " is empty - add this project id to that list under " + SETTINGS_ENTRY
                + " and retry (an empty list blocks every project)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.rehearsal.whitelist_empty", key);
    }

    public static ServiceException projectNotListed(long projectId, String key) {
        String message = "The rehearsal batch did not start: project " + projectId
                + " is not in the launch project whitelist " + key + " - add that id under "
                + SETTINGS_ENTRY + " and retry (until then that project keeps its batch as is)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.rehearsal.project_not_listed",
                        String.valueOf(projectId), key);
    }

    /** Risk card door: the conversation carried no usable batch id. */
    public static ServiceException batchIdMissing() {
        String message = "Reading a rehearsal risk card needs a batch number (batchId) - add the"
                + " batch number shown on the draft confirmation receipt or the rehearsal launch"
                + " receipt (example: batchId 512), or look that number up on the \"Execution"
                + " Batches\" page and retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("plans.rehearsal.batch_id_missing");
    }

    /** Risk card door: the batch row is gone, nothing was read. */
    public static ServiceException batchNotFound(long batchId) {
        String message = "Batch " + batchId + " does not exist or has been deleted, so no result"
                + " ledger was read - use the batch number shown on the draft confirmation receipt,"
                + " or check that number on the \"Execution Batches\" page to confirm the batch"
                + " exists";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("plans.rehearsal.batch_not_found", String.valueOf(batchId));
    }

    /** Risk card door: the batch belongs to another project. */
    public static ServiceException batchOutOfProject(long batchId) {
        String message = "Batch " + batchId + " is not in the current project, so no result ledger"
                + " was read - switch the top-bar project to the one that owns this batch and retry,"
                + " or check the owning project of that batch on the \"Execution Batches\" page";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("plans.rehearsal.batch_out_of_project", String.valueOf(batchId));
    }
}
