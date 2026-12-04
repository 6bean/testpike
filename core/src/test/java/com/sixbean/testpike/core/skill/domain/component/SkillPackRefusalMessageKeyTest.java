package com.sixbean.testpike.core.skill.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SKILL package refusals carry a stable message key so the UI can render the sentence in the
 * reader's language; the readable message stays the fallback for CLI callers and logs.
 */
class SkillPackRefusalMessageKeyTest {

    private final SkillPackSupport support = new SkillPackSupport();

    @Test
    void missingMarkdownEntryCarriesMessageKey() {
        byte[] packageWithoutMarkdown = SkillPackSupport.buildZip("readme.txt", "not a skill body");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.extractFirstMarkdown(packageWithoutMarkdown));

        assertEquals("skill.pack.noMarkdownEntry", ex.getMessageKey());
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains(".md"), ex.getMessage());
        assertTrue(ex.getMessage().contains("SKILL management page"), ex.getMessage());
    }

    @Test
    void emptyContentCarriesMessageKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.parseMarkdown("   \n  "));

        assertEquals("skill.pack.emptyContent", ex.getMessageKey());
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("SKILL management page"), ex.getMessage());
    }

    @Test
    void missingFrontmatterCarriesMessageKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.parseMarkdown("body without frontmatter"));

        assertEquals("skill.pack.missingFrontmatter", ex.getMessageKey());
        assertTrue(ex.getMessage().contains("frontmatter"), ex.getMessage());
    }

    @Test
    void nonNumericTypeCarriesMessageKeyWithBothParameters() {
        String markdown = "---\nname: sample\ntype: script\ntags: [a]\n---\nbody\n";

        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.parseMarkdown(markdown));

        assertEquals("skill.pack.typeNotNumeric", ex.getMessageKey());
        assertEquals("script", ex.getParams()[0]);
        assertEquals(SkillType.allLabels(), ex.getParams()[1]);
        assertTrue(ex.getMessage().contains(SkillType.allLabels()), ex.getMessage());
    }

    @Test
    void malformedYamlCarriesMessageKeyWithCauseText() {
        String markdown = "---\nname: sample\ntype: 1\nextra: [unclosed\n---\nbody\n";

        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.parseMarkdown(markdown));

        assertEquals("skill.pack.yamlParseFailed", ex.getMessageKey());
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(String.valueOf(ex.getParams()[0]).length() > 0);
    }
}
