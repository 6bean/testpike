package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the page element library and the site
 * survey doors: an unusable start address, an element status outside the
 * known range, a status move that the lifecycle table does not allow and a
 * survey request missing its page address or its project anchor.
 *
 * <p>Every sentence echoes the offending value, quotes the on-screen entry
 * that repairs it and states the next step. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class WebElementRefusals {

    private static final String LIBRARY_PAGE = "\"Page element library\"";

    private WebElementRefusals() {
    }

    public static ServiceException startUrlBlank() {
        return new ServiceException(
                "The start address is empty - enter the full address of the first page,"
                        + " for example \"https://shop.example.com/orders\", then submit again",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.start_url.blank");
    }

    public static ServiceException startUrlUnrecognized(String url) {
        return new ServiceException(
                "The start address \"" + url + "\" is not a recognizable address - check the"
                        + " spelling in the start address field (the field above the page list), keep the http:// or https:// prefix, then submit again",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.start_url.unrecognized", url);
    }

    public static ServiceException startUrlUnusable(String url) {
        return new ServiceException(
                "The start address \"" + url + "\" has no host - rewrite it as a full address"
                        + " starting with http:// or https:// and carrying a domain name,"
                        + " for example \"https://shop.example.com/orders\", then submit again",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.start_url.unusable", url);
    }

    public static ServiceException statusOutOfRange(int status) {
        return new ServiceException(
                "The element status " + status + " is outside the allowed range 0 to 3"
                        + " (0 candidate, 1 confirmed, 2 stale, 3 retired) - set one of those"
                        + " values, or check the current status of the element in the "
                        + LIBRARY_PAGE + " list before changing it",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.status.out_of_range", String.valueOf(status));
    }

    public static ServiceException statusTransitionRejected(String from, String to) {
        return new ServiceException(
                "An element status cannot move from \"" + from + "\" to \"" + to + "\""
                        + " (candidate to confirmed or retired, confirmed to stale or retired,"
                        + " stale to confirmed or retired, retired is final) - pick an allowed"
                        + " move, or check the current status of the element in the "
                        + LIBRARY_PAGE + " list before retrying",
                BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("webelement.status.transition_rejected", from, to);
    }

    public static ServiceException surveyUrlMissing() {
        return new ServiceException(
                "A page survey needs the page address first - fill in \"Page URL\" in the"
                        + " \"Start a full page survey\" dialog (for example"
                        + " \"https://shop.example.com/orders\"), then click \"Start survey\"",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.survey.url_missing");
    }

    public static ServiceException surveyProjectMissing() {
        return new ServiceException(
                "A full page survey needs a project anchor - pick a project in the header"
                        + " project picker, open the " + LIBRARY_PAGE + " page and click"
                        + " \"Survey this page\" to start it again",
                BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("webelement.survey.project_missing");
    }
}
