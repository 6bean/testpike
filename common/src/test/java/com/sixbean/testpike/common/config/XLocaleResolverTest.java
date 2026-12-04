package com.sixbean.testpike.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the request-entry locale channel (X-Locale header ->
 * LocaleContextHolder for the whole synchronous request thread).
 * Resolution rule: an "en*" tag selects English, everything else
 * (missing, blank, unknown, any zh tag) falls back to Chinese — the
 * product default. The bean must be published under the DispatcherServlet
 * well-known name so every web module picks it up without extra wiring.
 */
class XLocaleResolverTest {

    private final XLocaleResolver resolver = new XLocaleResolver();

    private Locale resolve(String headerValue) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (headerValue != null) {
            request.addHeader("X-Locale", headerValue);
        }
        return resolver.resolveLocale(request);
    }

    @Test
    void englishTagResolvesToEnglish() {
        assertEquals(Locale.US, resolve("en-US"));
        assertEquals(Locale.US, resolve("en"));
    }

    @Test
    void chineseTagResolvesToChinese() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve("zh-CN"));
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve("zh-TW"));
    }

    @Test
    void missingBlankOrUnknownFallsBackToChineseDefault() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve(null));
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve("  "));
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve("fr-FR"));
        assertEquals(Locale.SIMPLIFIED_CHINESE, resolve("%%%"));
    }

    @Test
    void configPublishesResolverUnderDispatcherWellKnownName() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.register(LocalePropagationConfig.class);
            ctx.refresh();
            Object bean = ctx.getBean(DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME);
            assertNotNull(bean);
            assertTrue(bean instanceof LocaleResolver);
        }
    }
}
