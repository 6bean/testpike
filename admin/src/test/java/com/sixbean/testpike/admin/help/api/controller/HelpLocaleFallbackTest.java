package com.sixbean.testpike.admin.help.api.controller;

import com.sixbean.testpike.admin.help.infrastructure.remote.client.CoreHelpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Help doors follow the live UI locale even when a caller omits ?lang=: the
 * blank-parameter road must resolve through the shared X-Locale entry
 * resolver (registered as the request locale), never a second header parse.
 */
class HelpLocaleFallbackTest {

    private final CoreHelpClient client = mock(CoreHelpClient.class);
    private final HelpController controller = new HelpController(client);

    @AfterEach
    void clearRequestLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void blankLangResolvesToEnglishWhenHeaderSelectedEnglishTrack() {
        LocaleContextHolder.setLocale(java.util.Locale.US);
        controller.list(null);
        verify(client).list(eq("en"));

        controller.detail("A", "");
        verify(client).detail(eq("A"), eq("en"));
    }

    @Test
    void blankLangResolvesToChineseForDefaultTrack() {
        LocaleContextHolder.setLocale(java.util.Locale.SIMPLIFIED_CHINESE);
        controller.list(null);
        verify(client).list(eq("zh"));
    }

    @Test
    void explicitLangWinsOverRequestLocale() {
        LocaleContextHolder.setLocale(java.util.Locale.SIMPLIFIED_CHINESE);
        controller.list("en");
        verify(client).list(eq("en"));
    }
}
