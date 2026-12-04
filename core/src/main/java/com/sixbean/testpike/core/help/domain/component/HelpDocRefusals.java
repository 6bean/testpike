package com.sixbean.testpike.core.help.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the help chapter surface: the domain code
 * lookup, the version write and the missing version key.
 *
 * <p>Every sentence names the offending value, quotes the entry that repairs it
 * and states the next action. Each refusal carries its stable dictionary key
 * plus positional values; the English sentence stays as the fallback for clients
 * that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the help drawer, the
 * system settings page and the help entry next to the top-bar page name.
 */
public final class HelpDocRefusals {

    private HelpDocRefusals() {
    }

    public static ServiceException domainCodeRequired() {
        String message = "The help chapter domain code is empty - click the \"?\" help entry to the"
                + " right of the page name in the top bar to open the chapter (it passes the current"
                + " page domain code automatically), or pass a concrete domain code in the request";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("help.doc.domain_code_required");
    }

    public static ServiceException versionRequired() {
        String message = "The help chapter version is empty - fill in a version value (for example"
                + " 2026-11-26 18:30) in the help page header before saving";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("help.doc.version_required");
    }

    public static ServiceException versionKeyMissing(String configKey) {
        String message = "The help chapter version key " + configKey + " is missing - check whether the"
                + " key exists on the \"System Settings\" page and ask an administrator to seed it when"
                + " absent, then save the version again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("help.doc.version_key_missing", String.valueOf(configKey));
    }
}
