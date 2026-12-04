package com.sixbean.testpike.common.exception;

/**
 * Immutable pair of the stable error key and the positional values its locale
 * sentence interpolates. Shared by the exception families that can surface a
 * keyed refusal, so the key transport lives in one place.
 */
public record RefusalKey(String key, Object[] params) {

    public static RefusalKey of(String key, Object... params) {
        return new RefusalKey(key, params);
    }
}
