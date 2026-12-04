package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;

/**
 * Single source for "field must not be blank" refusals raised by the judge
 * domain: the sentence stays a readable fallback while the dictionary key and
 * its parameters travel with the exception so the workbench can render it in
 * the reader's language.
 */
public final class RefusalText {

    private RefusalText() {
    }

    public static String require(String value, String label, String messageKey) {
        if (value == null || value.isBlank()) {
            throw new ValidationException(label + "不能为空")  // no-cjk-keep: user-facing message
                    .withMessageKey(messageKey);
        }
        return value.trim();
    }
}
