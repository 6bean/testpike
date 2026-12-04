package com.sixbean.testpike.common.util;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Renders one display sentence from a resource bundle, so services never
 * assemble user-visible wording in code.
 *
 * <p>Bundle files live under {@code locales/} and keep the zh-first wording
 * that the UI has always shown; per-request locale switching travels through
 * the keyed error channel ({@code message_key} + {@code params}) on the
 * client side. Positional values are passed in order as {0}, {1}, ...</p>
 *
 * <p>Call sites that render outside a request (message consumers, scheduled
 * rounds) pass the locale they already bound to the thread, so the sentence
 * follows the operator's language instead of the JVM default.</p>
 */
public final class LocaleBundleText {

    private LocaleBundleText() {
    }

    /**
     * Resolve {@code key} in {@code bundle} for the JVM default locale and
     * interpolate the positional values. The pattern itself is returned
     * unchanged when no values are given, so plain sentences are never run
     * through the formatter.
     */
    public static String text(String bundle, String key, Object... args) {
        return text(Locale.getDefault(), bundle, key, args);
    }

    /**
     * Same resolution for an explicit locale (a consumer thread that already
     * bound the originating request track). The default-locale fallback is
     * disabled on purpose: {@code getBundle(name, locale)} otherwise prefers
     * the JVM default locale's bundle over the base one, so a host running in
     * English would answer English for a Chinese request.
     */
    public static String text(Locale locale, String bundle, String key, Object... args) {
        Locale target = locale == null ? Locale.getDefault() : locale;
        String pattern = ResourceBundle.getBundle(bundle, target,
                ResourceBundle.Control.getNoFallbackControl(
                        ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
        if (args == null || args.length == 0) {
            return pattern;
        }
        return new MessageFormat(pattern).format(args);
    }
}
