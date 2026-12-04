package com.sixbean.testpike.common.aichat;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single-source guard for the canonical attachment-key shape shared by the
 * chat image and chat document channels: trim, match against the channel's
 * own pattern, refuse by name when the value is foreign, and read the
 * project-slice segment. Extraction reason: both channels carried byte-shape
 * identical validation bodies (R40 second consumer); the refusal wording and
 * pattern stay with each channel so messages do not drift.
 */
public final class ChatAttachmentKeyShape {

    private ChatAttachmentKeyShape() {
    }

    /**
     * Trim the raw key and match it against the channel pattern.
     *
     * @throws ServiceException naming the offending key when it is foreign
     */
    public static Matcher match(Pattern shape, String objectKey, String refusalPrefix) {
        String key = objectKey == null ? "" : objectKey.trim();
        Matcher matcher = shape.matcher(key);
        if (!matcher.matches()) {
            throw new ServiceException(refusalPrefix + key, BizErrorCode.VALIDATION_ERROR);
        }
        return matcher;
    }

    /**
     * Read the project-slice segment of a canonical key in one channel shape.
     *
     * @throws ServiceException naming the key when it is not a channel key
     */
    public static long projectIdOf(Pattern shape, String objectKey, String refusalPrefix) {
        return Long.parseLong(match(shape, objectKey, refusalPrefix).group(1));
    }
}
