package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the MCP plane under the R63 smart-guidance
 * contract: the tool-call ledger shape gate (blank record, illegal caller or
 * success flag, missing or oversized tool name, missing server/tool dimension)
 * and the session-confirmation door (incomplete draft, unwired write domain,
 * blank or stale confirm reference, illegal decision word, landing failure).
 * Every user-reachable refusal raised by those flows is phrased here so one L2
 * test can pin the three elements (offending value echoed, on-screen repair
 * entry quoted, action word for the next step) without booting infrastructure,
 * and so the same sentence never lives in two call sites.
 *
 * <p>Each refusal carries its stable dictionary key plus the positional values
 * the localized sentence interpolates; the English sentence stays as the
 * fallback so a client that cannot render the key still reads a complete
 * sentence.
 *
 * <p>The quoted literals must match the shipped English UI wording: the "MCP
 * Services" page with its "Connect test" action and its "Tool selection"
 * dialog, and the "AI chat" panel with its draft card. Keep them in sync when
 * the screens change.
 */
public final class McpCallRefusals {

    /** Repair entry quoted for ledger-shape refusals. */
    public static final String LEDGER_ENTRY = "the tool-call report payload";

    /** Repair entry quoted for tool-selection refusals. */
    public static final String SERVICES_ENTRY = "the \"MCP Services\" page";

    /** Tool action that completes a session-confirmation grant. */
    public static final String CONFIRM_TOOL = "mcp.review.confirm";

    private McpCallRefusals() {
    }

    public static ServiceException recordBlank() {
        String message = "A tool-call ledger record is required but the payload was empty - post one"
                + " complete ledger object in " + LEDGER_ENTRY + " and submit again (example:"
                + " tool_name=create_case, caller=mcp, success=1)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.record_blank");
    }

    public static ServiceException callerIllegal(String caller) {
        String message = "Tool-call ledger caller \"" + caller + "\" is not accepted - set caller to"
                + " mcp (external call), ai (generation chain) or user (human run) in "
                + LEDGER_ENTRY + " and report again (correct form: caller=mcp)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.caller_illegal", caller);
    }

    public static ServiceException successFlagIllegal(Integer success) {
        String message = "Tool-call ledger success flag " + success + " is not accepted - set success"
                + " to 0 (failed) or 1 (succeeded) in " + LEDGER_ENTRY
                + " and submit again (correct form: success=1)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.success_flag_illegal", success);
    }

    public static ServiceException toolNameMissing() {
        String message = "Tool-call ledger has no tool name - fill the tool_name parameter with the"
                + " tool that was actually called in " + LEDGER_ENTRY
                + " and submit again (example: tool_name=create_case)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.tool_name_missing");
    }

    public static ServiceException toolNameTooLong(int max, int actual) {
        String message = "Tool name is limited to " + max + " characters but tool_name is " + actual
                + " characters - shorten tool_name to the limit in " + LEDGER_ENTRY
                + " and submit again (correct form: keep only the tool name, drop the description)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.tool_name_too_long", max, actual);
    }

    public static ServiceException dimensionMissing() {
        String message = "Tool-call ledger needs at least one of server_id (direct MCP call) or tool_id"
                + " (HTTP / executor tool) - server_id is listed on " + SERVICES_ENTRY
                + ", tool_id is the numeric id of a tool registered in this system";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.call.dimension_missing");
    }

    public static ServiceException draftIncomplete() {
        String message = "A session confirmation needs the draft domain, payload and summary - fill"
                + " all three in the write-tool call and issue the grant again (correct form: all"
                + " three non-blank)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.draft_incomplete");
    }

    public static ServiceException domainUnwired(String domain) {
        String message = "Write domain \"" + domain + "\" is not wired to session confirmation, so no"
                + " grant can be issued - switch to a wired write domain (the list lives in the"
                + " \"Tool selection\" dialog on " + SERVICES_ENTRY + ") or confirm the draft card in"
                + " the \"AI chat\" panel after signing in";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.domain_unwired", domain);
    }

    public static ServiceException confirmRefBlank() {
        String message = "Confirm reference confirm_ref is empty - issue the write action again to get"
                + " a receipt carrying confirm_ref, then call " + CONFIRM_TOOL + " to finish";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.ref_blank");
    }

    public static ServiceException decisionIllegal(String decision) {
        String message = "Confirm decision only accepts accept or reject but got decision=\"" + decision
                + "\" , which took no effect and the confirm reference is still usable - call "
                + CONFIRM_TOOL + " again with decision=accept or reject";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.decision_illegal", decision);
    }

    public static ServiceException grantInvalid() {
        String message = "Confirm reference is invalid, expired or already handled - if the change is"
                + " still needed, call the write tool again for a fresh confirm_ref and confirm it"
                + " before it expires (lifetime is set by config key mcp.confirm.ttl-seconds)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.grant_invalid");
    }

    public static ServiceException landFailed(String reason) {
        String message = "Draft landing failed: " + reason + " ; the confirm reference is void - fix"
                + " the named reason, issue the write action again for a new confirm reference;"
                + " field rules are described in the tool notes of the \"Tool selection\" dialog on "
                + SERVICES_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.land_failed", reason);
    }
}
