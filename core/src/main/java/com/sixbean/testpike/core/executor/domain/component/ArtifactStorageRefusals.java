package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the artifact storage door under the smart
 * guidance contract: upload grants (task id / project id), view urls, byte
 * writes and the read-side mapping shared by the S3-compatible gateway and the
 * Aliyun OSS provider.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and states the next action, so the three elements can be pinned
 * from one class without booting infrastructure. Each refusal carries its
 * stable dictionary key plus positional values; the English sentence stays as
 * the fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the execution surface.
 * Keep them in sync when the screens change.
 */
public final class ArtifactStorageRefusals {

    /** Execution surface quoted by every repair path. */
    public static final String EXECUTION_CENTER = "\"Execution center\"";

    /** Executor surface quoted by the read-failure repair path. */
    public static final String EXECUTOR_POOL = "\"Executor pool\"";

    private ArtifactStorageRefusals() {
    }

    public static ServiceException taskRequired() {
        String message = "Uploading an artifact requires the task id but this request carried none -"
                + " retry from the task row in the " + EXECUTION_CENTER + " page (example: taskId=1024)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.artifact.task_required");
    }

    public static ServiceException projectRequired() {
        String message = "Artifact upload requires the project id - select the project in the top bar,"
                + " or retry with projectId set (example: projectId=7)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.artifact.project_required");
    }

    public static ServiceException viewKeyRequired() {
        String message = "Opening an artifact requires its object key but this request carried none -"
                + " reopen the artifact from the task row in the " + EXECUTION_CENTER
                + " page (example: exec/1024/screenshot_step.png)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.artifact.view_key_required");
    }

    public static ServiceException writeKeyRequired() {
        String message = "Writing an artifact requires the object key but this request carried none -"
                + " retry with the key set (example: artifacts/run-7/report.html)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.artifact.write_key_required");
    }

    public static ServiceException keyRequired() {
        String message = "The artifact key is empty, so this request carries no artifact path -"
                + " reopen the task artifacts from the " + EXECUTION_CENTER + " page,"
                + " and start a new run if it still fails";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.artifact.key_required");
    }

    public static ServiceException notFound(String key) {
        String message = "Artifact object " + key + " does not exist - it may have expired under the"
                + " retention period; start a new run for this task in the " + EXECUTION_CENTER
                + " page to regenerate it";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("executor.artifact.not_found", key);
    }

    public static ServiceException readFailed(String upstream) {
        String message = "Reading the artifact failed: " + upstream + " - the storage gateway is"
                + " temporarily unreachable; reopen the artifact in the " + EXECUTION_CENTER
                + " page later, and if it keeps failing check the node self-check report in the "
                + EXECUTOR_POOL + " view";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.artifact.read_failed", upstream);
    }
}
