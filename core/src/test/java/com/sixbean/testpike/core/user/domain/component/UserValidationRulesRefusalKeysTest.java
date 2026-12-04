package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Account field checks refuse a save before it reaches the database; each
 * refusal carries the stable message key plus the values the reader-language
 * sentence interpolates (field label, submitted role).
 */
class UserValidationRulesRefusalKeysTest {

    @Test
    void passwordFormatCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> UserValidationRules.validatePassword("short", "Initial password"));

        assertEquals("user.account.password_format", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Initial password"}, refusal.getParams());
    }

    @Test
    void unsupportedRoleCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> UserValidationRules.validateRole(9));

        assertEquals("user.account.role_unsupported", refusal.getMessageKey());
        assertArrayEquals(new Object[]{9}, refusal.getParams());
    }
}
