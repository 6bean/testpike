package com.sixbean.testpike.core.prompt.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.prompt.api.dto.PromptTemplateItem;
import com.sixbean.testpike.core.prompt.api.dto.PromptTemplateSaveInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Prompt template refusals must carry the dictionary key with its positional
 * values so the prompt template page renders each sentence in the reader's
 * language; the Chinese sentence stays as the readable fallback. Runs on the
 * real slot DB (no mocks); fixture rows are tagged and removed by tag.
 */
@SpringBootTest(classes = CoreApplication.class)
class PromptTemplateRefusalKeysTest {

    private static final String FIXTURE_LIKE = "ut-i18n-prompt.%";

    @Autowired
    private PromptTemplateService service;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbc.update("DELETE FROM tp_ai_golden_drift_verdict WHERE template_name LIKE ?", FIXTURE_LIKE);
        jdbc.update("DELETE FROM tp_prompt_template WHERE name LIKE ?", FIXTURE_LIKE);
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    @Test
    void rollbackNamesMissingVersion() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.rollback(999999941L, 1L));
        assertRefusalKey(refusal, "prompt.template.source_missing", 999999941L);
    }

    @Test
    void statusFilterNamesIllegalValue() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.latestByStatus("ut-i18n-prompt.x", "d", 9));
        assertRefusalKey(refusal, "prompt.template.status_invalid", 9);
    }

    @Test
    void promotionNamesMissingVersion() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.promote(999999942L));
        assertRefusalKey(refusal, "prompt.template.version_missing", 999999942L);
    }

    @Test
    void promotionNamesNonGrayStatus() {
        PromptTemplateItem saved = service.save(new PromptTemplateSaveInput(
                "ut-i18n-prompt.full", "d", "body", 1L));
        jdbc.update("UPDATE tp_prompt_template SET status = 2 WHERE id = ?", saved.id());

        ValidationException refusal = assertThrows(ValidationException.class,
                () -> service.promote(saved.id()));
        assertRefusalKey(refusal, "prompt.template.not_gray", 2);
    }

    @Test
    void requiredFieldsCarryTheirOwnKeys() {
        ValidationException blankName = assertThrows(ValidationException.class,
                () -> service.save(new PromptTemplateSaveInput("  ", "d", "c", 1L)));
        assertRefusalKey(blankName, "prompt.template.name_required");

        ValidationException blankDomain = assertThrows(ValidationException.class,
                () -> service.save(new PromptTemplateSaveInput("ut-i18n-prompt.x", null, "c", 1L)));
        assertRefusalKey(blankDomain, "prompt.template.domain_required");

        ValidationException blankContent = assertThrows(ValidationException.class,
                () -> service.save(new PromptTemplateSaveInput("ut-i18n-prompt.x", "d", "   ", 1L)));
        assertRefusalKey(blankContent, "prompt.template.content_required");
    }
}
