package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for executor registration, heartbeats, the
 * self-check entry and the step-protocol snapshot payload: a registration form
 * is validated before a row is written, a heartbeat is checked against the
 * registry, and the snapshot payload is validated element by element before any
 * row is stored.
 *
 * <p>Every sentence states what is wrong, quotes the on-screen entry that
 * repairs it, names the accepted shape and states the next action. Each refusal
 * carries its stable dictionary key plus positional values, so the interface
 * layer can render the sentence in the user's language; the English sentence
 * stays as the fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the executor pool and
 * the execution center. Keep them in sync when the screen changes.
 */
public final class ExecutorRefusals {

    private ExecutorRefusals() {
    }

    public static ServiceException registerNameRequired() {
        String message = "The executor registration has no name (name is blank), so"
                + " the machine cannot be listed or claimed by tasks. Enter a name in"
                + " the executor start configuration and register again (Executor pool),"
                + " format: runner-sh-01.";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.registry.name_required");
    }

    public static ServiceException registerNameTooLong(int length) {
        String message = "The executor name is " + length + " characters long, above the"
                + " 50 character limit, so it would be truncated in the pool list."
                + " Shorten it and register again (Executor pool), format: runner-sh-01.";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.registry.name_too_long", length);
    }

    public static ServiceException heartbeatNotRegistered(long executorId) {
        String message = "Executor " + executorId + " is not registered (no row in the"
                + " executor pool), so the heartbeat cannot update any status. Let the"
                + " executor process finish one registration first and retry"
                + " (Executor pool).";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("executor.registry.heartbeat_not_registered", executorId);
    }

    public static ServiceException selfCheckNotFound(long executorId) {
        String message = "Executor " + executorId + " does not exist (the id is not in the"
                + " executor pool), so the self-check has nothing to inspect. Pick a real"
                + " machine row and open its self-check page again (Executor pool).";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("executor.registry.self_check_not_found", executorId);
    }

    public static ServiceException snapshotShapeInvalid(String actualType) {
        String message = "The protocol snapshot payload is a " + actualType
                + ", not an array, so the step trail cannot be read. Have the executor"
                + " report protocolSnapshots as a JSON array inside the task result and"
                + " retry (Execution center), format: protocolSnapshots=[{...}].";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.snapshot.shape_invalid", actualType);
    }

    public static ServiceException snapshotStepNoMissing(int position) {
        String message = "Snapshot element " + position + " carries no stepNo, so the frame"
                + " cannot be attached to a step of the run. Add the step number to every"
                + " element and report the result again (Execution center), format:"
                + " \"stepNo\": 1.";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.snapshot.step_no_missing", position);
    }

    public static ServiceException snapshotStepNoNotNumber(String stepNo) {
        String message = "Snapshot stepNo is \"" + stepNo + "\", a string rather than a"
                + " number, so steps cannot be ordered. Remove the quotes and report the"
                + " result again (Execution center), format: \"stepNo\": 1.";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.snapshot.step_no_not_number", stepNo);
    }

    public static ServiceException snapshotSerializeFailed(String cause) {
        String message = "The protocol snapshot could not be serialized to JSON ("
                + cause + "), so this run's step trail would be lost. Check the payload"
                + " for values that cannot be serialized, such as circular references,"
                + " replace them with plain values and report the result again"
                + " (Execution center).";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.snapshot.serialize_failed", cause);
    }
}
