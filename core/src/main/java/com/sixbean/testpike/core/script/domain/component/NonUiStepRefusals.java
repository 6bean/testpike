package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for non-UI script steps (database and HTTP
 * steps): a missing connection name, a missing request address, a production
 * target, a host outside the allow list, and the two project-owner gates of
 * the data-write step.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the case editing
 * surfaces. Keep them in sync when the screens change.
 */
public final class NonUiStepRefusals {

    private NonUiStepRefusals() {
    }

    public static ServiceException connectionMissing(String action) {
        String message = "The database step (" + action + ") is missing its connection name"
                + " - fill in conn on that step (connections are configured under"
                + " Project -> Environment management, placeholders such as {{ENV:DB_SIT}}"
                + " are supported)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("script.nonui.connection_missing", action);
    }

    public static ServiceException requestAddressMissing() {
        String message = "The HTTP request step is missing its target address"
                + " - fill in the url field on that step (format: starts with http:// or"
                + " https://, for example https://api.example.com/orders; placeholders such"
                + " as {{ENV:VAR}} reference the variables configured under"
                + " Project -> Environment management)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("script.nonui.request_address_missing");
    }

    public static ServiceException productionBlocked(String url) {
        String message = "The HTTP request step targets a production environment (" + url
                + ") - test scripts may not call production; switch to a test-environment"
                + " address (the block list is read from the config key"
                + " testpike.prod-blacklist, environment variable TESTPIKE_PROD_BLACKLIST;"
                + " ask an administrator to change the deployment config and restart core)";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("script.nonui.production_blocked", url);
    }

    public static ServiceException hostNotAllowed(String host, String allowHosts) {
        String message = "The HTTP request step host \"" + host
                + "\" is not in the exec.http.allow-hosts allow list (" + allowHosts
                + ") - ask an administrator to add the allowed domain";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("script.nonui.host_not_allowed", host, allowHosts);
    }

    public static ServiceException ownerIdentityMissing() {
        String message = "Only the project owner may save a data-write step (sql.exec):"
                + " this request carries no login identity - open the case from"
                + " \"Case management\" into its detail page and save again";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("script.nonui.owner_identity_missing");
    }

    public static ServiceException ownerRequired() {
        String message = "Only the project owner may save a data-write step (sql.exec)"
                + " (AI does not generate it, it must be written explicitly) - check your"
                + " role under \"Project management\" > \"Member management\"; if you are not"
                + " the owner, ask the owner to add the step";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("script.nonui.owner_required");
    }
}
