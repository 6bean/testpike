package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the page-ledger page key: an empty address,
 * a missing http(s) scheme, a missing host name and a non-numeric port.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and shows a usable example. Each refusal carries its stable
 * dictionary key; the English sentence stays as the fallback for clients that
 * cannot render the key.
 */
public final class PageKeyRefusals {

    /** Screen that hosts the page address field of one element entry. */
    public static final String PAGE_LIBRARY_ENTRY = "\"Page Element Library\"";

    /** Example address reused by every sentence so the shape stays consistent. */
    public static final String EXAMPLE_URL = "https://example.com/order/list";

    private PageKeyRefusals() {
    }

    public static ServiceException urlRequired() {
        String message = "The page address cannot be empty - enter the full http(s) address in "
                + PAGE_LIBRARY_ENTRY + ", for example " + EXAMPLE_URL;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webElement.pageKey.url_required");
    }

    public static ServiceException schemeRequired(String rawUrl) {
        String message = "The page address must start with http:// or https:// and carry a host name"
                + " (current value " + rawUrl + ") - change it to a full address in "
                + PAGE_LIBRARY_ENTRY + ", for example " + EXAMPLE_URL;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webElement.pageKey.scheme_required", rawUrl);
    }

    public static ServiceException hostRequired(String rawUrl) {
        String message = "The page address is missing its host name (current value " + rawUrl
                + ") - enter the full URL in " + PAGE_LIBRARY_ENTRY
                + ", for example " + EXAMPLE_URL;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webElement.pageKey.host_required", rawUrl);
    }

    public static ServiceException portInvalid(String rawUrl) {
        String message = "The port in the page address is not a number (current value " + rawUrl
                + ") - change it to a numeric port in " + PAGE_LIBRARY_ENTRY
                + ", for example https://example.com:8080/order/list";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webElement.pageKey.port_invalid", rawUrl);
    }
}
