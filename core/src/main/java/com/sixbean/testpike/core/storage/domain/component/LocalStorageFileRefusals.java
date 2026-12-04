package com.sixbean.testpike.core.storage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the local storage signed-link file
 * endpoints: a structurally invalid object key, a key that escapes the storage
 * root and a link whose signature or validity window does not check out.
 *
 * <p>Every sentence echoes the offending key, quotes the on-screen entry that
 * repairs it and states the next step. Each refusal carries its stable
 * dictionary key plus the key as a positional value; the English sentence stays
 * as the fallback for clients that cannot render the key.
 */
public final class LocalStorageFileRefusals {

    private LocalStorageFileRefusals() {
    }

    public static ServiceException keyInvalid(String key) {
        String message = "Object key is invalid (empty or starting with a slash): " + key
                + " - the address may have been edited or only partly pasted; click \"Download\""
                + " in the original list row again or start the upload again to get a fresh link;"
                + " a valid key has no leading slash, for example 2/script/202609/aabb1122-a.txt";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.file.key_invalid", String.valueOf(key));
    }

    public static ServiceException keyEscaped(String key) {
        String message = "Object key escapes the storage root (it contains a parent segment or an"
                + " empty segment): " + key + " - the address may have been edited or only partly"
                + " pasted; click \"Download\" in the original list row again or start the upload"
                + " again to get a fresh link; every segment must be a real directory name, for"
                + " example 3/recording/202609/ccdd3344.webm";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.file.key_escaped", String.valueOf(key));
    }

    public static ServiceException linkInvalid(String key) {
        String message = "The file link is invalid or has expired (signature mismatch or past the"
                + " validity window): " + key + " - click \"Download\" on the original page again or"
                + " start the upload again, and the system issues a link with a fresh expiry";
        return new ServiceException(message, BizErrorCode.FORBIDDEN)
                .withMessageKey("storage.file.link_invalid", String.valueOf(key));
    }
}
