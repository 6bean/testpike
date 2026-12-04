package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the MCP write-confirmation gate: issuing a
 * one-shot reference, consuming it, and the corrupt-value branch.
 *
 * <p>Every sentence names what could not be done, quotes the entry that repairs
 * it and states the next action. Each refusal carries its stable dictionary key
 * plus positional values; the English sentence stays as the fallback for clients
 * that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the confirmation dialog
 * and the AI chat panel. Keep them in sync when the screens change.
 */
public final class McpConfirmRefusals {

    private McpConfirmRefusals() {
    }

    public static ServiceException storeUnavailable() {
        String message = "The write confirmation service is unavailable (the confirmation code could not"
                + " be saved because the cache service did not respond) and nothing was changed -"
                + " start the write operation again after a minute to get a new confirmation code;"
                + " if it keeps failing, ask a system administrator to check the cache service"
                + " configuration in \"System Settings\"";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.store_unavailable");
    }

    public static ServiceException unreadable() {
        String message = "The write confirmation service is unavailable (the confirmation code could not"
                + " be verified because the cache service did not respond); this confirmation did not"
                + " take effect - start the write operation again to get a new confirmation code, then"
                + " confirm; if it keeps failing, ask a system administrator to check the cache service"
                + " configuration in \"System Settings\"";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.unreadable");
    }

    public static ServiceException corrupt(String confirmRef) {
        String message = "Confirmation code \"" + confirmRef + "\" is in an unknown state and could not"
                + " be parsed; this confirmation did not take effect - start the write operation again"
                + " to get a new confirm_ref, or confirm from the draft card in the \"AI Chat\" panel";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.corrupt", String.valueOf(confirmRef));
    }
}
