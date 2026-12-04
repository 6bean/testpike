package com.sixbean.testpike.core.cluster.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the cluster component ledger under the R63
 * smart-guidance contract: the upsert shape gate (missing or oversized node id,
 * missing or oversized component family, unsupported source) and the platform
 * release baseline rewrite (missing version).
 *
 * <p>Every sentence names the offending value or field, quotes the payload
 * entry that repairs it, and states the next action, so the three elements can
 * be pinned from one class without booting infrastructure. Each refusal
 * carries its stable dictionary key plus positional values; the English
 * sentence stays as the fallback for clients that cannot render the key.
 *
 * <p>The quoted literals must match the shipped English UI wording of the
 * cluster component surface. Keep them in sync when the screens change.
 */
public final class ClusterComponentRefusals {

    /** Repair entry quoted for ledger-shape refusals. */
    public static final String REPORT_PAYLOAD = "the component report payload";

    /** Repair entry quoted for release baseline refusals. */
    public static final String RELEASE_REQUEST = "the release request";

    /** Node identifier length limit, mirroring the ledger column. */
    public static final int NODE_ID_MAX = 120;

    /** Component family length limit, mirroring the ledger column. */
    public static final int FAMILY_MAX = 80;

    private ClusterComponentRefusals() {
    }

    public static ServiceException nodeRequired() {
        String message = "Component ledger upsert requires the node identifier (node_id) but the payload"
                + " left it blank - fill node_id in " + REPORT_PAYLOAD
                + " and submit again (example: node_id=\"192.0.2.7\")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.node_required");
    }

    public static ServiceException nodeTooLong(int max, int actual) {
        String message = "Node identifier is limited to " + max + " characters but this submission is "
                + actual + " characters - shorten node_id in " + REPORT_PAYLOAD
                + " and submit again (example: a host name or IP address)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.node_too_long", max, actual);
    }

    public static ServiceException familyRequired() {
        String message = "Component ledger upsert requires the component family (component_family) but the"
                + " payload left it blank - fill component_family in " + REPORT_PAYLOAD
                + " and submit again (example: component_family=\"chrome\")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.family_required");
    }

    public static ServiceException familyTooLong(int max, int actual) {
        String message = "Component family identifier is limited to " + max + " characters but this"
                + " submission is " + actual + " characters - shorten component_family in " + REPORT_PAYLOAD
                + " and submit again (example: chrome, chromedriver)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.family_too_long", max, actual);
    }

    public static ServiceException sourceInvalid(String allowed, String current) {
        String message = "Component ledger source \"" + current + "\" is not accepted - set source to one of "
                + allowed + " in " + REPORT_PAYLOAD
                + " and submit again (correct form: source=\"manual\")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.source_invalid", allowed, current);
    }

    public static ServiceException releaseTargetRequired() {
        String message = "Rewriting the platform release baseline requires the version number but the"
                + " request left it blank - fill the version in " + RELEASE_REQUEST
                + " and retry (example: 1.4.2)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("cluster.component.release_target_required");
    }
}
