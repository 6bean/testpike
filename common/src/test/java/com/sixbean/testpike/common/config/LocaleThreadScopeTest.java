package com.sixbean.testpike.common.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Thread-bound locale scope : MQ consumers run on pooled
 * threads, so the locale carried by the message must be bound for the turn
 * and the previous value restored afterwards — a leaked binding would answer
 * the next unrelated turn in the wrong language. Normalisation reuses the
 * single entry rule of {@link XLocaleResolver}: missing, blank or
 * unsupported tags bind the Chinese default.
 */
class LocaleThreadScopeTest {

    private org.springframework.context.i18n.LocaleContext previous;

    @BeforeEach
    void rememberThreadLocale() {
        previous = LocaleContextHolder.getLocaleContext();
    }

    @AfterEach
    void restoreThreadLocale() {
        if (previous == null) {
            LocaleContextHolder.resetLocaleContext();
        } else {
            LocaleContextHolder.setLocaleContext(previous);
        }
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

    /**
     * Mechanism guard for the CI-only cross-class defect: a scope closed on a
     * thread that had NO prior binding must leave the thread unbound again.
     * Restoring the resolved locale instead of the binding would park a bound
     * context on the shared surefire thread, and a bound context outranks
     * LocaleContextHolder.setDefaultLocale forever — the next test class's
     * Chinese default would silently keep losing to the runner's en-US.
     */
    @Test
    void closeOnAnUnboundThreadLeavesNoBindingBehind() {
        LocaleContextHolder.resetLocaleContext();
        LocaleContextHolder.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            assertEquals(Locale.US, LocaleContextHolder.getLocale());
        }
        assertNull(LocaleContextHolder.getLocaleContext(),
                "bind/close must be transparent on a previously unbound thread");
        assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale(),
                "with no residue the Chinese default wins again");
        LocaleContextHolder.resetLocaleContext();
        LocaleContextHolder.setDefaultLocale(Locale.US);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("zh-CN")) {
            assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleContextHolder.getLocale());
        }
        assertNull(LocaleContextHolder.getLocaleContext(),
                "the same transparency holds whichever track the scope carried");
    }

    @AfterEach
    void clearDefaultLocale() {
        LocaleContextHolder.setDefaultLocale(null);
    }
}
