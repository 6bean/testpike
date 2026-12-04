package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.mock.api.dto.MockRefusalReason;

import java.util.List;

/**
 * Single-source refusal wording for the mock runtime doors under the R63
 * smart-guidance contract: opening or sealing a recording box, replaying a
 * box into stub rules, promoting a live hit into a stub, landing hit traffic
 * into the ledger, and storing or serving the AI fallback answer. Every
 * user-reachable refusal raised by
 * those flows is phrased here so one L2 test can pin the three elements
 * (offending value echoed, on-screen repair entry quoted, action word for
 * the next step) without booting infrastructure, and so the same sentence
 * never lives in two call sites.
 *
 * <p>Every refusal also carries its stable dictionary key plus the positional
 * values the localized sentence interpolates, so the frontend renders the
 * user's language while the English sentence stays as the fallback.
 *
 * <p>The quoted labels must match the shipped English frontend wording:
 * the Recording Replay page with its Open Box dialog (Upstream Base URL),
 * the Traffic Inspector page with its promote action, the Mock Spaces page
 * with its Publish space action, the Dead Letters page and the System
 * Configs page. Keep them in sync when the screens change.
 */
public final class MockRuntimeRefusals {

    /** Repair entry quoted for every recording-box door. */
    public static final String RECORDING_ENTRY = "the Recording Replay page";

    /** Repair entry quoted for hit rows and their promotion refusals. */
    public static final String INSPECTOR_ENTRY = "the Traffic Inspector page";

    /** Repair entry quoted for space-level attributions. */
    public static final String SPACE_ENTRY = "the Mock Spaces page";

    /** Repair entry quoted for batches the ledger refused to land. */
    public static final String DEAD_LETTER_ENTRY = "the Dead Letters page";

    /** Repair entry quoted for the dual AI-fallback switches. */
    public static final String CONFIGS_ENTRY = "the System Configs page";

    /** On-screen label of the promote action on a hit row. */
    public static final String PROMOTE_ACTION = "\"Make this request a stub rule\"";

    private MockRuntimeRefusals() {
    }

    public static ServiceException recordingSpaceNotPublished(long spaceId) {
        String message = "The Mock space (ID=" + spaceId + ") you submitted is not published - draft or retired"
                + " spaces serve no traffic and have nothing to record, so opening the recording"
                + " box was refused; open \"Mock Spaces\" and click \"Publish space\" on that row,"
                + " then go back to \"Recording Replay\" and click \"Open Box\" again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.recording_space_not_published", spaceId);
    }

    public static ServiceException recordingTargetBlank() {
        String message = "\"Upstream Base URL\" was left blank - the proxy has no address to forward to, so"
                + " opening the recording box was refused; fill in \"Upstream Base URL\" (e.g."
                + " http://svc.test/api) in the \"Open Box\" form on \"Recording Replay\" and"
                + " submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.recording_target_blank");
    }

    public static ServiceException recordingTargetIllegal(String target) {
        String message = "\"Upstream Base URL\" value \"" + target + "\" is not a valid http/https address"
                + " (missing scheme or host), so the proxy cannot resolve a forwarding target;"
                + " correct \"Upstream Base URL\" to a valid address (e.g. http://svc.test/api)"
                + " in the \"Open Box\" form on \"Recording Replay\" and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.recording_target_illegal", target);
    }

    public static ServiceException recordingBoxAlreadyOpen(long spaceId) {
        String message = "Space ID=" + spaceId + " already has a recording box in status \"Recording\", and"
                + " only one box may be open per space; click \"Seal\" on the running row on"
                + " \"Recording Replay\" to close the current batch, then open a new box";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.recording_box_already_open", spaceId);
    }

    public static ServiceException recordingBoxAlreadySealed(long recordingId, String status) {
        String message = "Recording box ID=" + recordingId + " is currently \"" + status + "\", not recording,"
                + " so there is no box left to seal; to capture another batch, click \"Open Box\""
                + " again for that space on \"Recording Replay\"";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.recording_box_already_sealed", recordingId, status);
    }

    /** Ghost box row: the caller supplies its own error code (not-found or validation). */
    public static ServiceException recordingBoxMissing(long recordingId, int code) {
        String message = "No recording box with ID=" + recordingId + " was found - it may have been deleted or"
                + " pruned past the retention window; reselect the space on " + RECORDING_ENTRY + " and"
                + " check the box list, and if the row is gone click \"Open Box\" to start a fresh batch";
        return new ServiceException(message, code)
                .withMessageKey("mock.runtime.recording_box_missing", recordingId);
    }

    /** Frames that arrive after the seal no longer land in any box. */
    public static ServiceException frameBatchAfterSeal(long recordingId) {
        String message = "Recording box ID=" + recordingId + " is already sealed, so frames that arrive"
                + " after the seal are no longer recorded - this whole batch was returned"
                + " unlanded; to keep capturing traffic, open \"Recording Replay\" and click"
                + " \"Open Box\" to start a fresh box for that space";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.frame_after_seal", recordingId);
    }

    /** Hit-ledger queries against a ghost space refuse with the workbench path. */
    public static ServiceException hitLedgerSpaceMissing(long spaceId) {
        String message = "Mock space ID=" + spaceId + " does not exist or was deleted, so its hit ledger"
                + " has nothing to show; open " + SPACE_ENTRY + ", pick another published space,"
                + " enter its \"Space Workbench\" and view the \"Traffic Inspector\" tab there";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("mock.runtime.hit_ledger_space_missing", spaceId);
    }

    public static ServiceException hitSpaceMismatch(long hitId, Long ownerSpaceId, long selectedSpaceId) {
        String message = "Hit record ID=" + hitId + " belongs to space " + ownerSpaceId + " while you selected"
                + " space " + selectedSpaceId + "; promoting across spaces would write another"
                + " space's traffic into the current one, so it was refused - switch to the record's"
                + " own space on " + INSPECTOR_ENTRY + " before clicking " + PROMOTE_ACTION;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.hit_space_mismatch", hitId, ownerSpaceId, selectedSpaceId);
    }

    public static ServiceException hitNoResponseToPromote(long hitId) {
        String message = "Hit record ID=" + hitId + " captured no response (transport-error rows from failed"
                + " forwarding have no response body), and a stub rule cannot be invented without a"
                + " real recorded response; pick a row that carries a status code on "
                + INSPECTOR_ENTRY + " and click " + PROMOTE_ACTION;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.hit_no_response_to_promote", hitId);
    }

    public static ServiceException hitRowMissing(long hitId) {
        String message = "Hit record ID=" + hitId + " does not exist or was pruned past the retention window,"
                + " so it cannot be turned into a rule; open " + INSPECTOR_ENTRY + " and reselect the"
                + " space and time range to confirm the row is still there, and if it is gone record"
                + " a fresh batch on " + RECORDING_ENTRY + " before clicking " + PROMOTE_ACTION + " again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("mock.runtime.hit_row_missing", hitId);
    }

    public static ServiceException hitLedgerSpaceKeyBlank() {
        String message = "This batch of reported hit traffic carried no \"spaceKey\" (space routing key), so"
                + " the ledger cannot decide which space owns it - the whole batch was refused and"
                + " kept in the dead-letter queue instead of being dropped silently; click the dead"
                + " letters entry on " + DEAD_LETTER_ENTRY + " to see the refused details, add"
                + " \"spaceKey\" to the reporting side's configuration and report again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.hit_ledger_space_key_blank");
    }

    public static ServiceException hitLedgerSpaceKeyUnknown(String spaceKey) {
        String message = "The space routing key \"" + spaceKey + "\" in this hit batch matches no existing"
                + " space (it may have been deleted), so the whole batch was refused and kept in the"
                + " dead-letter queue instead of being dropped silently; open " + SPACE_ENTRY
                + " to confirm whether that key's space still exists, and if not click the reporting"
                + " side's configuration to point \"spaceKey\" at an existing space and report again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("mock.runtime.hit_ledger_space_key_unknown", spaceKey);
    }

    public static ServiceException fallbackSpaceIdMissing() {
        String message = "The AI fallback answer to store is missing \"spaceId\" - the fallback cache is"
                + " isolated per space, so the row cannot be attributed and the store was refused;"
                + " open " + SPACE_ENTRY + " to verify the space ID, then have the caller re-submit"
                + " with \"spaceId\" set";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.fallback_space_id_missing");
    }

    public static ServiceException fallbackStatusOutOfRange(int status) {
        String message = "The HTTP status " + status + " of the AI-generated answer is outside the valid range"
                + " 100..599, and storing it would make it unreplayable later, so the store was"
                + " refused; have the generation chain set \"HTTP status\" to a valid code (e.g. 200"
                + " or 503) and re-submit";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.fallback_status_out_of_range", status);
    }

    public static ServiceException fallbackBodyNull() {
        String message = "The AI-generated answer has no body field (it is null) - an empty payload must be"
                + " expressed as an empty string, and a missing field means the generation chain"
                + " produced an incomplete artifact, so the store was refused; have the generation"
                + " chain fill \"body\" with a complete payload (e.g. \"body\": \"\") and re-submit";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.fallback_body_null");
    }

    public static ServiceException fallbackSnapshotUnserializable(String reason) {
        String message = "The AI-generated answer snapshot cannot be serialized to JSON, so the store was"
                + " refused; reason: " + reason + " - have the generation chain check the"
                + " \"response snapshot\" payload for content JSON cannot represent (e.g. an object"
                + " graph with reference cycles), then re-submit";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.fallback_snapshot_unserializable", reason);
    }

    public static ServiceException fallbackGateClosed(String label, String key) {
        String message = "\"" + label + "\" is currently off (config key " + key + ") - the AI fallback answer"
                + " is gated by the master switch ai.mock.enabled and the application-point switch"
                + " ai.mock.llm-fallback together, and either one being off prevents any fallback"
                + " answer from being generated or stored; to use this capability, open "
                + CONFIGS_ENTRY + " and change the switch to on, then retry";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("mock.runtime.fallback_gate_closed", label, key);
    }

    /** Replay into a space that does not own the box is refused. */
    public static ServiceException playbackBoxSpaceMismatch(long recordingId, Long boxSpaceId,
                                                            long requestedSpaceId) {
        String message = "Recording box ID=" + recordingId + " belongs to space " + boxSpaceId
                + " while you asked to replay into space " + requestedSpaceId + "; rules from"
                + " another space's traffic must not land here - click \"Refresh\", switch to"
                + " space " + boxSpaceId + " on " + SPACE_ENTRY + ", then start the replay again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.playback_box_space_mismatch",
                        recordingId, boxSpaceId, requestedSpaceId);
    }

    /** Replay mode intake names the received value and the legal set. */
    public static ServiceException playbackModeUnknown(String mode) {
        String message = "Replay mode only accepts \"strict\" (one rule per recorded URL) or"
                + " \"fuzzy\" (same endpoint merged into one template rule), but \"" + mode
                + "\" was received - relaunch the replay from the space's \"Space Workbench\""
                + " with strict or fuzzy selected";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.playback_mode_unknown", mode);
    }

    /** Cassette reference stamped but the stored object is gone. */
    public static ServiceException playbackCassetteMissing(String cassetteRef) {
        String message = "The cassette file of this recording box (" + cassetteRef + ") is gone, so the"
                + " box cannot be replayed - open the space on " + SPACE_ENTRY + ", enter its"
                + " \"Space Workbench\" recording panel and capture a fresh batch";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.playback_cassette_missing", cassetteRef);
    }

    /** Box row gone between selection and replay call. */
    public static ServiceException playbackBoxMissing() {
        String message = "The recording box does not exist or was deleted - open " + SPACE_ENTRY + ","
                + " enter the space's \"Space Workbench\" and select a recording box again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.runtime.playback_box_missing");
    }

    /** Allowlist not configured: the proxy door stays closed. */
    public static ServiceException recordingAllowlistMissing() {
        String message = "Recording and proxying are off by default: system config"
                + " \"mock.proxy.allowlist\" has no allowed upstream hosts yet - an"
                + " administrator must configure the allowlist (comma-separated, wildcards"
                + " like *.example.com supported) on " + CONFIGS_ENTRY
                + ", then open the box again";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("mock.runtime.recording_allowlist_missing");
    }

    /** Host outside the allowlist: SSRF guard refuses. */
    public static ServiceException recordingHostNotAllowlisted(String host) {
        String message = "Upstream host \"" + host + "\" is not inside \"mock.proxy.allowlist\","
                + " so the request was refused to prevent server-side request forgery - an"
                + " administrator must add that host (or a matching wildcard) on"
                + " " + CONFIGS_ENTRY + " before this upstream can be recorded";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("mock.runtime.recording_host_not_allowlisted", host);
    }

    /** Zero budget: no model call happens, plain miss semantics stand. */
    public static MockRefusalReason fallbackBudgetZero(String budgetKey) {
        String message = "The AI fallback per-answer token budget is 0 (config key " + budgetKey + "),"
                + " so unmatched requests keep the original miss semantics without any model"
                + " call - raise the budget on " + CONFIGS_ENTRY + " to enable fallback answers";
        return new MockRefusalReason(message, "mock.runtime.fallback_budget_zero",
                List.of(budgetKey));
    }

    /** Corrupt cached artifact is never served. */
    public static MockRefusalReason fallbackCacheRowUnparsable() {
        String message = "The cached row's response snapshot cannot be parsed, so it is refused as a"
                + " fallback answer and the request keeps the plain miss semantics - regenerate"
                + " the answer for this fingerprint or re-record the traffic";
        return new MockRefusalReason(message, "mock.runtime.fallback_cache_unparsable");
    }

    /** Oversized generation is refused before storing. */
    public static MockRefusalReason fallbackOverBudget(long tokensSpent, int budget, String budgetKey) {
        String message = "This generation cost " + tokensSpent + " tokens, above the per-answer budget"
                + " of " + budget + " (config key " + budgetKey + "), so the answer was not"
                + " stored - raise the budget on " + CONFIGS_ENTRY
                + " or shorten the prompt, then retry";
        return new MockRefusalReason(message, "mock.runtime.fallback_over_budget",
                List.of(tokensSpent, budget, budgetKey));
    }

    /** Space row without an owning project: model routing has no anchor. */
    public static MockRefusalReason fallbackNoProjectRoute() {
        String message = "The fallback space row is missing or has no owning project, so model routing"
                + " has no anchor - the request keeps the plain miss semantics; confirm the"
                + " space's project on " + SPACE_ENTRY + " and retry";
        return new MockRefusalReason(message, "mock.runtime.fallback_no_project_route");
    }

    /** Provider leg down: degrade honestly. */
    public static MockRefusalReason fallbackChannelUnavailable(String exceptionClass) {
        String message = "The model answer channel is currently unavailable (" + exceptionClass + "),"
                + " so the request degrades to the plain miss semantics - retry later, or"
                + " check that ai-service and its model provider are reachable";
        return new MockRefusalReason(message, "mock.runtime.fallback_channel_unavailable",
                List.of(exceptionClass));
    }

    /** Incomplete artifact is never served. */
    public static MockRefusalReason fallbackArtifactIncomplete() {
        String message = "The model answer artifact is incomplete (no body, or a status outside"
                + " 100..599), so it is refused as a fallback answer and the request keeps"
                + " the plain miss semantics - have the generation chain fill \"body\" and a"
                + " valid \"HTTP status\", then retry";
        return new MockRefusalReason(message, "mock.runtime.fallback_artifact_incomplete");
    }
}
