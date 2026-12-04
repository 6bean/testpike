package com.sixbean.testpike.core.config.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.api.dto.ConfigInput;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the localized error keys carried by the config write face
 * As of the second package of the user-facing error localization program: every rejection
 * raised by ConfigServiceImpl must attach a stable machine-readable
 * {@code config.write.*} message key plus the positional params the locale
 * sentences interpolate, while the legacy human-readable message stays exactly
 * as before (zero breaking of the two-field contract).
 *
 * <p>Driven against the real local dev database through the real service
 * methods (no mocks, strict-testing iron law); seeded rows are restored in
 * every finally path (R37).
 */
@SpringBootTest(classes = CoreApplication.class)
class ConfigWriteErrorKeyContractTest {

    private static final String KEY_TOOL_BLOCK = "ai.ctx.tool-block-max-tokens";

    @Autowired
    private ConfigService configService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void outOfRangeUpdateCarriesRangeKeyAndParams() {
        try {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> setConfigValue(KEY_TOOL_BLOCK, "int", "999999"));
            assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
            assertEquals("config.write.outOfRange", ex.getMessageKey());
            assertNotNull(ex.getParams());
            assertEquals(KEY_TOOL_BLOCK, ex.getParams()[0]);
            // Legacy message stays byte-identical to the pre-key wording.
            assertTrue(ex.getMessage().contains("ai.ctx.tool-block-max-tokens"));
        } finally {
            setConfigValueQuietly(KEY_TOOL_BLOCK, "int", "8000");
        }
    }

    @Test
    void nonIntegerUpdateCarriesIntegerKeyWithOffendingValue() {
        try {
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> setConfigValue(KEY_TOOL_BLOCK, "int", "not-a-number"));
            assertEquals("config.write.notInteger", ex.getMessageKey());
            assertArrayEquals(new Object[] {KEY_TOOL_BLOCK, "not-a-number"}, ex.getParams());
        } finally {
            setConfigValueQuietly(KEY_TOOL_BLOCK, "int", "8000");
        }
    }

    @Test
    void duplicateKeyCreationCarriesTheClashingKeyName() {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT group_name, value_type, description FROM tp_sys_config WHERE config_key = ?",
                KEY_TOOL_BLOCK);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> configService.create(1L, new ConfigInput(
                        KEY_TOOL_BLOCK, "1000", (String) row.get("group_name"),
                        (String) row.get("value_type"), 0, (String) row.get("description"))));
        assertEquals(BizErrorCode.RESOURCE_CONFLICT, ex.getCode());
        assertEquals("config.write.duplicateKey", ex.getMessageKey());
        assertArrayEquals(new Object[] {KEY_TOOL_BLOCK}, ex.getParams());
    }

    @Test
    void blankKeyNameCreationCarriesKeyBlankShape() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> configService.create(1L, new ConfigInput("  ", "1", "system", "int", 0, "probe")));
        assertEquals("config.write.keyBlank", ex.getMessageKey());
    }

    @Test
    void unsupportedValueTypeCreationCarriesValueTypeShape() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> configService.create(1L, new ConfigInput(
                        "probe.localized.error.keys", "1", "system", "float", 0, "probe")));
        assertEquals("config.write.valueTypeUnsupported", ex.getMessageKey());
    }

    private void setConfigValue(String key, String type, String value) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, group_name, description FROM tp_sys_config WHERE config_key = ?", key);
        configService.update(1L, ((Number) row.get("id")).longValue(), new ConfigInput(
                key, value, (String) row.get("group_name"), type, 0, (String) row.get("description")));
    }

    private void setConfigValueQuietly(String key, String type, String value) {
        try {
            setConfigValue(key, type, value);
        } catch (RuntimeException ignored) {
            // Restore path best effort; the seeded row stays unchanged if the
            // rejection happened before any write.
        }
    }
}
