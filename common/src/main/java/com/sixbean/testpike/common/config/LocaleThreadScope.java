package com.sixbean.testpike.common.config;

import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * Binds a message-carried UI locale to the current thread for the duration
 * of one turn (try-with-resources), then restores the previous value.
 * MQ consumers run on pooled threads where no HTTP header exists, so the
 * locale of the originating request is carried as a DTO field and bound
 * here; the restore keeps a leaked locale off the next unrelated task on
 * the same thread. Normalisation reuses the single entry rule of
 * {@link XLocaleResolver} (R40: extracted when ChatRunConsumer found its
 * second consumer in ExploreConsumer — one bind/restore shape, no copies).
 */
public final class LocaleThreadScope implements AutoCloseable {

    private final LocaleContext previous;

    private LocaleThreadScope(LocaleContext previous) {
        this.previous = previous;
    }

    /**
     * Binds the thread locale to the track the tag normalises to (missing,
     * blank or unsupported tags bind the Chinese default).
     */
    public static LocaleThreadScope bind(String localeTag) {
        LocaleContext previous = LocaleContextHolder.getLocaleContext();
        LocaleContextHolder.setLocale(XLocaleResolver.parse(localeTag));
        return new LocaleThreadScope(previous);
    }

    /**
     * Snapshots the CURRENT thread's UI locale and wraps {@code body} so the
     * locale is re-bound on whichever thread runs it, for the body's duration
     * only. Async pumps (the SSE tail virtual threads) must use this: the
     * locale holder is thread-bound, so a bare spawn silently reads the JVM
     * default and every outbound hop then stamps the wrong X-Locale track.
     * Same bind/restore shape as the MQ consumers — one rule, no copies.
     */
    public static Runnable wrapCurrentLocale(Runnable body) {
        String tag = LocaleContextHolder.getLocale().toLanguageTag();
        return () -> {
            try (LocaleThreadScope ignored = bind(tag)) {
                body.run();
            }
        };
    }

    @Override
    public void close() {
        // Restore the BINDING, not the resolved locale: a resolved-value
        // restore always leaves a bound context on the thread, and a bound
        // context outranks LocaleContextHolder.setDefaultLocale forever
        // after — that cross-class override was the CI-only hint-language
        // defect (bound en-US residue from a locale-carry test beat the
        // next class's Chinese default on runner JVMs).
        if (previous == null) {
            LocaleContextHolder.resetLocaleContext();
        } else {
            LocaleContextHolder.setLocaleContext(previous);
        }
    }
}
