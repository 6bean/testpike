package com.sixbean.testpike.aiservice.repair.domain.component;

import com.sixbean.testpike.aiservice.aichat.domain.component.ChatBehaviorDirectives;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Output-language clause wiring for the repair-draft leg : every
 * repair draft card produced through the shared prompt template must carry
 * exactly one clause from the single source
 * {@link ChatBehaviorDirectives#outputLanguageClause} so titles, step
 * descriptions and outcomes follow the UI locale, not the message language.
 * Both repair legs (chat draft + script repair loop) build their messages
 * here, so the assertion lives at the one assembly point (R40).
 */
class RepairPromptTemplateLanguageClauseTest {

    private Locale previousLocale;

    @BeforeEach
    void rememberThreadLocale() {
        previousLocale = LocaleContextHolder.getLocale();
    }

    @AfterEach
    void restoreThreadLocale() {
        LocaleContextHolder.setLocale(previousLocale);
    }

    private static String systemHead(List<ChatMessage> messages) {
        return messages.get(0).content();
    }

    private static int countClause(String head) {
        return head.split(java.util.regex.Pattern.quote(
                ChatBehaviorDirectives.OUTPUT_LANGUAGE_LINE), -1).length - 1;
    }

    @Test
    void chineseTrackAppendsExactlyOneClause() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        List<ChatMessage> messages = new RepairPromptTemplate()
                .messages("{\"steps\":[]}", "element not found");
        String head = systemHead(messages);
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(zh-CN)"),
                "default track must name the zh-CN tag: " + head);
    }

    @Test
    void englishTrackClauseNamesTheEnUsTag() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = systemHead(new RepairPromptTemplate()
                .messages("HEAD", "{\"steps\":[]}", "stale locator", null));
        assertEquals(1, countClause(head));
        assertTrue(head.contains("(en-US)"),
                "english track must name the en-US tag: " + head);
    }

    @Test
    void visionVariantCarriesTheSameClause() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = systemHead(new RepairPromptTemplate()
                .messages("HEAD", "{\"steps\":[]}", "detail", "https://x/y.png"));
        assertEquals(1, countClause(head));
        assertTrue(head.contains("(en-US)"));
    }
}
