package com.sixbean.testpike.aiservice.classify.domain.component;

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
 * Output-language clause wiring for the failure-attribution leg (
 * The classification note rendered on the
 * execution report face must follow the UI locale carried by the MQ
 * payload (bound to the thread by ClassifyConsumer via
 * LocaleThreadScope), not the language of the raw error detail. Both
 * template variants (text and vision) build their messages here, so the
 * assertion lives at the one assembly point (R40, same shape as the
 * repair-draft precedent).
 */
class FailureClassifyPromptTemplateLanguageClauseTest {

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
        List<ChatMessage> messages = new FailureClassifyPromptTemplate()
                .messages(2, "connection refused", "HEAD");
        String head = systemHead(messages);
        assertEquals(1, countClause(head),
                "the language clause must appear exactly once per assembly");
        assertTrue(head.contains("(zh-CN)"),
                "default track must name the zh-CN tag: " + head);
    }

    @Test
    void englishTrackClauseNamesTheEnUsTag() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = systemHead(new FailureClassifyPromptTemplate()
                .messages(2, "connection refused", null, "HEAD"));
        assertEquals(1, countClause(head));
        assertTrue(head.contains("(en-US)"),
                "english track must name the en-US tag: " + head);
    }

    @Test
    void visionVariantCarriesTheSameClause() {
        LocaleContextHolder.setLocale(Locale.US);
        String head = systemHead(new FailureClassifyPromptTemplate()
                .messages(1, "timeout", "https://x/y.png", "HEAD"));
        assertEquals(1, countClause(head));
        assertTrue(head.contains("(en-US)"));
    }
}
