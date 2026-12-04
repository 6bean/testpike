package com.sixbean.testpike.common.config;

import com.sixbean.testpike.common.client.RestClientInvoker;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.lang.Nullable;
import org.springframework.web.servlet.LocaleResolver;

import java.util.Locale;

/**
 * Entry-point locale resolver: the UI locale travels on the X-Locale header
 * (stamped once by the shared axios road and forwarded hop-by-hop by
 * RestClientInvoker). Resolution rule matches the product's two-track locale
 * set — an "en" language tag selects English, anything else (missing, blank,
 * unsupported) falls back to the Chinese default. Registered through
 * LocalePropagationConfig under DispatcherServlet's well-known bean name so
 * the request thread automatically exposes it via LocaleContextHolder.
 */
public class XLocaleResolver implements LocaleResolver {

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        return parse(request.getHeader(RestClientInvoker.LOCALE_HEADER));
    }

    /**
     * Pure mapping kept separate so tests and future call sites share one
     * rule. Never returns null: an unresolvable tag is the Chinese default,
     * matching the product fallback contract.
     */
    public static Locale parse(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return Locale.SIMPLIFIED_CHINESE;
        }
        Locale candidate = Locale.forLanguageTag(rawHeader.trim());
        if ("en".equalsIgnoreCase(candidate.getLanguage())) {
            return Locale.US;
        }
        return Locale.SIMPLIFIED_CHINESE;
    }

    /**
     * Tag form of the same single rule, for payloads that carry the locale
     * as a string (the MQ run message cannot ship a Locale object).
     */
    public static String normalizeTag(String rawTag) {
        return parse(rawTag).toLanguageTag();
    }

    /**
     * Locale tag of the current request thread, normalised by the same rule.
     * Publish sites that put user-facing prose onto a message call this one
     * method, so the tag carried by the event is always the tag the UI runs in.
     */
    public static String currentTag() {
        return normalizeTag(org.springframework.context.i18n.LocaleContextHolder
                .getLocale().toLanguageTag());
    }

    @Override
    public void setLocale(HttpServletRequest request, @Nullable HttpServletResponse response,
                          @Nullable Locale locale) {
        // Header-driven resolution is read-only per request; explicit switches
        // belong to the client. Kept as a no-op so the slot never claims a
        // server-side sticky locale.
    }
}
