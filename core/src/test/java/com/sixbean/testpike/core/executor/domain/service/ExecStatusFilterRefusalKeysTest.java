package com.sixbean.testpike.core.executor.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The task-list status filter is parsed against a fixed whitelist; both
 * refusal branches must carry a stable message key plus the offending value so
 * the page can say what was received and how to correct it, instead of showing
 * the raw server sentence.
 */
class ExecStatusFilterRefusalKeysTest {

    @Test
    void nonNumericStatusTokenCarriesKeyAndTheToken() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ExecTaskServiceImpl.parseStatusWhitelist("1,abc"));

        assertNotNull(refusal.refusalKey(), "the refusal must carry a stable message key");
        assertEquals("exec.task.status_filter_not_numeric", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"abc"}, refusal.refusalKey().params());
    }

    @Test
    void offWhitelistStatusCodeCarriesKeyAndTheCode() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ExecTaskServiceImpl.parseStatusWhitelist("7"));

        assertNotNull(refusal.refusalKey(), "the refusal must carry a stable message key");
        assertEquals("exec.task.status_filter_unknown", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{7}, refusal.refusalKey().params());
    }
}
