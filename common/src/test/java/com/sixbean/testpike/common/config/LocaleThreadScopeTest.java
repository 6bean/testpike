package com.sixbean.testpike.common.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Thread-bound locale scope : MQ consumers run on pooled
 * threads, so the locale carried by the message must be bound for the turn
 * and the previous value restored afterwards — a leaked binding would answer
 * the next unrelated turn in the wrong language. Normalisation reuses the
 * single entry rule of {@link XLocaleResolver}: missing, blank or
 * unsupported tags bind the Chinese default.
 */
class LocaleThreadScopeTest {

    private Locale previous;

    @BeforeEach
    void rememberThreadLocale() {
        previous = LocaleContextHolder.getLocale();
    }

    @AfterEach
    void restoreThreadLocale() {
        LocaleContextHolder.setLocale(previous);
    }

    @Test
    void bindSwitchesTheThreadLocaleToTheCarriedTrack() {
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        try (LocaleThreadScope scope = LocaleThreadScope.bind("en-US")) {
            assertEquals(Locale.US, LocaleContextHolder.getLocale());
        }
        assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale(),
                "close must restore the pre-binding value");
    }

    @Test
    void missingOrUnsupportedTagsBindTheChineseDefault() {
        LocaleContextHolder.setLocale(Locale.US);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(null)) {
            assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale());
        }
        assertEquals(Locale.US, LocaleContextHolder.getLocale(),
                "close restores the previous binding, not the JVM default");
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("fr-FR")) {
            assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale());
        }
    }
}
