package com.sixbean.testpike.core.repair.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the script repair workflow: an unsupported
 * repair outcome, a repair record attached to a missing case, a missing source
 * task, a vanished execution environment, and a record that cannot be read
 * back after writing.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class ScriptRepairRefusals {

    private ScriptRepairRefusals() {
    }

    public static ServiceException outcomeUnsupported(String raw) {
        String message = "Repair outcome must be one of 1=passed 2=not passed 3=skipped outside the gate"
                + " (current " + raw + ") - set outcome to one of those values and submit again,"
                + " for example outcome=1";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("repair.service.outcome_unsupported", raw);
    }

    public static ServiceException caseNotFound(Long caseId) {
        String message = "The case this repair record attaches to does not exist (case_id=" + caseId
                + ") - check the case number in the Test cases list, then start the repair again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("repair.service.case_not_found", String.valueOf(caseId));
    }

    public static ServiceException sourceTaskNotFound(Long sourceTaskId) {
        String message = "Source task does not exist (task_id=" + sourceTaskId
                + ") - search that task in the Execution center; if the task was cleaned up,"
                + " regenerate from the script area of the case detail, then repair again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("repair.service.source_task_not_found", String.valueOf(sourceTaskId));
    }

    public static ServiceException environmentChanged(Long sourceTaskId) {
        String message = "The original execution environment was deleted or its base URL changed,"
                + " so repair verification cannot start (task_id=" + sourceTaskId
                + ") - register the original base URL again under the project's Execution environments,"
                + " then retry";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("repair.service.environment_changed", String.valueOf(sourceTaskId));
    }

    public static ServiceException recordNotReadable(Long id) {
        String message = "The repair record could not be read back after writing (id=" + id
                + ") - refresh the AI repair records panel in the case detail later;"
                + " if it keeps failing, start the repair again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("repair.service.record_unreadable", String.valueOf(id));
    }
}
