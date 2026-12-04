package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the Mock space lifecycle doors under the
 * R63 smart-guidance contract: state transitions, TTL intake, routing-key
 * uniqueness, snapshot lookup, retire/delete reference blocks, optimistic-lock
 * conflicts, and the project/environment gates. Every user-reachable refusal
 * raised by those doors is phrased here so one sentence never lives in two
 * call sites and each message names the offending value plus a concrete repair
 * entry.
 *
 * <p>Every refusal also carries its stable dictionary key plus the positional
 * values the localized sentence interpolates, so the frontend renders the
 * user's language while the English sentence stays as the fallback.
 *
 * <p>The quoted labels must match the shipped English frontend wording: the
 * Mock Spaces page with its "New Mock Space" dialog, "Publish space" /
 * "Retire space" row actions and "Routing key" column, the space "Space
 * Workbench", the Projects page with its environment list, and the System
 * Configs page. Keep them in sync when the screens change.
 */
public final class MockSpaceRefusals {

    /** Repair entry quoted for every space-level door. */
    public static final String SPACE_ENTRY = "the Mock Spaces page";

    private MockSpaceRefusals() {
    }

    /** Unpublish (published -> draft) is refused: traffic may already ride it. */
    public static ServiceException transitionUnpublish() {
        String message = "A published space cannot be taken back to draft - it may already serve"
                + " simulated traffic; to stop serving it, click \"Retire space\" on that row"
                + " on " + SPACE_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.transition_unpublish");
    }

    /** Retired is terminal: copy the space instead of reviving it. */
    public static ServiceException transitionRevive() {
        String message = "A retired space cannot be revived (its history stays for traceability);"
                + " to serve traffic again, click \"Copy\" on that row on the \"Mock Spaces\" page"
                + " and publish the copy";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.transition_revive");
    }

    /** Draft -> retire is a no-op edge; deletion is the honest exit. */
    public static ServiceException transitionDraftRetire() {
        String message = "A draft space was never published, so there is nothing to retire;"
                + " if it is no longer needed, click \"Delete\" on that row on the "
                + "\"Mock Spaces\" page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.transition_draft_retire");
    }

    /** Any other edge: name the received values and the legal paths. */
    public static ServiceException transitionUnsupported(int from, int target) {
        String message = "Unsupported space state transition: " + from + " -> " + target
                + " (the only legal edges are draft -> published and published -> retired);"
                + " open " + SPACE_ENTRY + ", click \"Refresh\", confirm the row's status,"
                + " then use the matching row action";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.transition_unsupported", from, target);
    }

    /** TTL intake window 1..8760 hours with the received value named. */
    public static ServiceException ttlOutOfRange(int ttlHours) {
        String message = "\"TTL hours\" must be between 1 and 8760 (one year), but " + ttlHours
                + " was received - pass an integer inside that range for the create parameter"
                + " \"ttlHours\" (e.g. 24 means the space expires one day later)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.ttl_out_of_range", ttlHours);
    }

    /** Duplicate routing key: names the value and the format rule. */
    public static ServiceException spaceKeyTaken(String spaceKey) {
        String message = "Routing key \"" + spaceKey + "\" is already taken - it is part of the public"
                + " access path and must be unique platform-wide; choose another key"
                + " (start with a lowercase letter or digit; letters, digits, underscores and"
                + " hyphens allowed) or click \"Refresh\" on " + SPACE_ENTRY
                + " to check the existing spaces first";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("mock.space.key_taken", spaceKey);
    }

    /** Snapshot request without a routing key. */
    public static ServiceException snapshotKeyMissing() {
        String message = "The snapshot request carries no \"spaceKey\" (routing key) - every snapshot"
                + " must name a space; open the \"Mock Spaces\" page, read the value from the"
                + " \"Routing key\" column and send the request again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.snapshot_key_missing");
    }

    /** Snapshot for an unknown routing key. */
    public static ServiceException snapshotSpaceMissing(String spaceKey) {
        String message = "Mock space \"" + spaceKey + "\" does not exist - click \"Refresh\" on "
                + SPACE_ENTRY + ", check the \"Routing key\" column spelling against the row,"
                + " then request the snapshot again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.snapshot_space_missing", spaceKey);
    }

    /** Retire refused while references still hang off the space. */
    public static ServiceException retireBlocked(MockSpaceReferences references) {
        String message = "The space cannot be retired yet: " + references.summary()
                + " - after clearing them, click \"Refresh\" on " + SPACE_ENTRY
                + " and retry \"Retire space\" on that row";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("mock.space.retire_blocked", references.openRecordings(),
                        references.boundCases(), references.enabledSuites());
    }

    /** Optimistic-lock conflict, shared by the transition and policy doors. */
    public static ServiceException versionConflict(int expectedVersion) {
        String message = "The space was modified by someone else (expected version " + expectedVersion
                + " is stale) - click \"Refresh\" to load the latest version, then retry";
        return new ServiceException(message, BizErrorCode.VERSION_CONFLICT)
                .withMessageKey("mock.space.version_conflict", expectedVersion);
    }

    /** Deletion is draft-only; served spaces must go through retirement. */
    public static ServiceException deleteNotDraft() {
        String message = "Only draft spaces can be deleted; a space that already served traffic must"
                + " keep its traceability record - click \"Retire space\" on that row on the"
                + " \"Mock Spaces\" page instead";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.delete_not_draft");
    }

    /** Delete refused while references still hang off the draft space. */
    public static ServiceException deleteBlocked(MockSpaceReferences references) {
        String message = "The space cannot be deleted yet: " + references.summary()
                + " - after clearing them, click \"Refresh\" on " + SPACE_ENTRY
                + " and retry the row's delete action";
        return new ServiceException(message, BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("mock.space.delete_blocked", references.openRecordings(),
                        references.boundCases(), references.enabledSuites());
    }

    /** Space row gone between selection and call. */
    public static ServiceException spaceMissing() {
        String message = "The Mock space does not exist or was already deleted - click \"Refresh\" on "
                + SPACE_ENTRY + " and select a space that is still listed";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.missing");
    }

    /** Owning project missing at creation time. */
    public static ServiceException projectMissing() {
        String message = "The project does not exist, so no Mock space can be created (it may have been"
                + " deleted) - open the \"Projects\" page and confirm the project is listed, or"
                + " switch to a valid project in the top bar and retry";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.project_missing");
    }

    /** Environment unknown or foreign: identical answer, no existence leak. */
    public static ServiceException envMissing() {
        String message = "The selected environment does not exist or does not belong to this project"
                + " - open the \"Projects\" page, reselect it under the project's environment"
                + " list, or add a new environment there first and then bind it";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("mock.space.env_missing");
    }

    /** Production environments never host simulated traffic. */
    public static ServiceException envProduction() {
        String message = "Binding a Mock space to a production environment is refused - simulated"
                + " traffic must never impersonate the production lane; open the \"Projects\" page,"
                + " check the type shown per row in the project's environment list, and bind a"
                + " test or staging environment instead";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("mock.space.env_production");
    }

    /** JVM without SHA-256 cannot pin snapshots. */
    public static ServiceException sha256Unavailable() {
        String message = "The snapshot version could not be computed because this JVM is missing the"
                + " SHA-256 digest - pick a standard JDK (e.g. OpenJDK 21, verifiable with"
                + " \"java -version\") or one that ships SHA-256, then restart the core service";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.space.sha256_unavailable");
    }
}
