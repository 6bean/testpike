package com.sixbean.testpike.core.cluster.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.Map;

/**
 * Single-source refusal wording for the cluster command protocol endpoints
 * under the three-element guidance contract: the claim identity gate (neither
 * executor id nor enrollment token digest was sent), the receipt success flag,
 * and the numeric field parser shared by every command request.
 *
 * <p>Every sentence names the offending field or value, quotes the screen or
 * endpoint that repairs it, and states the next action, so the guidance can be
 * pinned from one class without booting infrastructure. Each refusal carries a
 * stable dictionary key plus positional values; the English sentence stays as
 * the fallback for clients that cannot render the key.
 *
 * <p>Quoted literals must match the shipped English UI wording of the executor
 * pool and upgrade center surfaces. Keep them in sync when the screens change.
 */
public final class ClusterCommandRefusals {

    /** Screen that lists executors and their ids. */
    public static final String EXECUTOR_POOL = "the \"Executor pool\" page";

    /** Endpoint that issues enrollment tokens. */
    public static final String ENROLL_ISSUE = "POST /internal/cluster/enroll-tokens";

    /** Field-by-field repair guidance quoted inside the numeric parser refusals. */
    private static final Map<String, String> FIELD_GUIDE = Map.of(
            "limit", "the value is a plain integer (example: \"limit\": 5); when omitted the request returns 5 commands",
            "executorId", "the executor id is listed on " + EXECUTOR_POOL,
            "targetId", "the target machine id is listed on " + EXECUTOR_POOL
                    + ", or pick it under the upgrade scope of a plan in Upgrade Center > Upgrade Plans",
            "commandId", "the command id comes from the poll response (POST /internal/cluster/commands/poll)"
                    + " or from the command list (GET /internal/cluster/commands)",
            "claimerId", "the claimer id is the executor that claimed the command; it is listed on " + EXECUTOR_POOL);

    private ClusterCommandRefusals() {
    }

    public static ServiceException claimerIdentityRequired(String receivedFields) {
        String message = "Claiming a command requires either the executor id or the enrollment token digest but"
                + " the request carried neither (fields received: " + receivedFields + ") - pass executorId for a"
                + " machine already in the pool (its id is listed on " + EXECUTOR_POOL + "), or pass tokenDigest for a"
                + " machine waiting to join (issue the token via " + ENROLL_ISSUE + " and fill in the SHA-256 digest"
                + " of its plain text, 64 hexadecimal characters)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.command.claimer_identity_required", receivedFields);
    }

    public static ServiceException resultFlagRequired(String current) {
        String message = "A command receipt must carry the boolean success flag but the request sent " + current
                + " - send \"success\": true when the command finished, or false with resultDetail explaining the"
                + " failure, in the body of POST /internal/cluster/commands/result";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.command.result_flag_required", current);
    }

    public static ServiceException fieldRequired(String field) {
        String message = "Command request is missing the required field " + field
                + " (format: plain integer, example: \"" + field + "\": 12) - " + guide(field)
                + "; add the field and send the request again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.command.field_required", field);
    }

    public static ServiceException fieldNotNumeric(String field, Object current) {
        String message = "Command request field " + field + " must be a number but received " + current
                + " (format: plain integer, example: \"" + field + "\": 12) - " + guide(field)
                + "; change it to a plain integer and send the request again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.command.field_not_numeric", field, String.valueOf(current));
    }

    private static String guide(String field) {
        return FIELD_GUIDE.getOrDefault(field, "carry the field in the request body");
    }
}
