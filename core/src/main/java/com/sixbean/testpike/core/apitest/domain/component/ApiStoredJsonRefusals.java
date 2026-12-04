package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Refusal wording for the stored-JSON column gate shared by the request and
 * collection save chains (headers, auth, assertions, precondition, loop and
 * the two collection defaults).
 *
 * <p>Every sentence names the offending field and its current value, quotes
 * the on-screen editor that repairs it and states whether anything was
 * stored. Each refusal carries its stable dictionary key; the English
 * sentence stays the fallback for clients that cannot render the key.
 */
public final class ApiStoredJsonRefusals {

    /** Page that hosts the request form and collection defaults. */
    public static final String API_TEST_ENTRY = "\"API Test\" page";

    private ApiStoredJsonRefusals() {
    }

    public static ServiceException notJson(String field, String raw) {
        String message = "The stored JSON of \"" + field + "\" is not valid JSON (current value: "
                + raw + ") - open the request form on the " + API_TEST_ENTRY
                + " and rewrite it as a complete structure that starts with { or ["
                + " (for example {\"key\": \"value\"}), then save again; nothing was stored";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.storedJson.notJson", field, raw);
    }

    public static ServiceException arrayRequired(String field) {
        String message = "The stored JSON of \"" + field + "\" must be an array of rows"
                + " (the [] form), but the current value is not an array - open the request form"
                + " on the " + API_TEST_ENTRY + " and change it into an array (for example []),"
                + " then save again; nothing was stored";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.storedJson.arrayRequired", field);
    }

    public static ServiceException objectRequired(String field) {
        String message = "The stored JSON of \"" + field + "\" must be an object"
                + " (the {} form), but the current value is not an object - open the request form"
                + " on the " + API_TEST_ENTRY + " and change it into an object (for example {}),"
                + " then save again; nothing was stored";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.storedJson.objectRequired", field);
    }

    public static ServiceException unreadable(String field) {
        String message = "The stored JSON of \"" + field + "\" cannot be parsed even after the"
                + " column was normalized, so the current action was not completed - reopen the"
                + " target request on the " + API_TEST_ENTRY + " and save the field again as valid"
                + " JSON that starts with { or [; if it keeps failing, contact the administrator";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("apitest.storedJson.unreadable", field);
    }
}
