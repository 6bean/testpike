package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the roam anomaly ledger: the detection
 * channel, the page address, the run ownership of one anomaly, the target
 * status of a close-loop step and the digest used for replay dedup.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and shows a usable example. Each refusal carries its stable
 * dictionary key; the English sentence stays as the fallback for clients that
 * cannot render the key.
 */
public final class RoamAnomalyRefusals {

    /** Page that hosts roam runs and their anomaly list. */
    public static final String EXPLORATION_ENTRY = "\"Autonomous exploration\" page";

    /** Drawer that lists the anomalies of one roam run. */
    public static final String DETAIL_ENTRY = "\"Process details\" drawer";

    private RoamAnomalyRefusals() {
    }

    public static ServiceException channelNotAllowed(String kind) {
        String message = "The roam anomaly was not recorded: the detection channel \"" + kind
                + "\" is not one of console, network, layout, dead-link and not-in-ledger - start"
                + " the exploration again with a supported channel; anomalies already booked are"
                + " listed in the " + DETAIL_ENTRY + " of the " + EXPLORATION_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("explore.roamAnomaly.channel_not_allowed", kind);
    }

    public static ServiceException pageUrlRequired() {
        String message = "The roam anomaly was not recorded: the page address is empty - enter the"
                + " address of the page to walk (for example https://example.com/orders) in the"
                + " \"New autonomous exploration\" dialog and start the run again; anomalies already"
                + " booked are listed in the " + DETAIL_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("explore.roamAnomaly.page_url_required");
    }

    public static ServiceException anomalyNotInRun(long anomalyId, long roamRunId) {
        String message = "Anomaly #" + anomalyId + " does not belong to roam run #" + roamRunId
                + " (or was already cleaned up by the retention policy), so the close-loop action"
                + " was refused - pick a row still listed in the " + DETAIL_ENTRY + " of that run"
                + " on the " + EXPLORATION_ENTRY;
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("explore.roamAnomaly.not_in_run", anomalyId, roamRunId);
    }

    public static ServiceException targetStatusNotAllowed(String targetStatus) {
        String message = "The anomaly status was not updated: \"" + targetStatus + "\" is not an"
                + " accepted target status (only drafted and dismissed are) - use the draft or"
                + " dismiss action on the anomaly row in the " + DETAIL_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("explore.roamAnomaly.target_status_not_allowed", targetStatus);
    }

    public static ServiceException digestUnavailable() {
        String message = "The roam anomaly was not recorded: the runtime is missing the SHA-256"
                + " digest - check that the core service runs on a supported JDK (for example 21)"
                + " and restart it, then start the exploration again";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("explore.roamAnomaly.digest_unavailable");
    }
}
