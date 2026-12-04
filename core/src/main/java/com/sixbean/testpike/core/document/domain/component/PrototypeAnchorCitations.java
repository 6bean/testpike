package com.sixbean.testpike.core.document.domain.component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads {@code [img#IMAGE_ID]} citations out of free text (single source for
 * the picture-anchor reference form written by the ai-service fusion
 * component {@code PrototypeContextInjector}).
 *
 * <p>The Map-round context externalises over-budget picture cards to a bare
 * reference the model may cite as a source anchor; when a preview item is
 * adopted, the citations in its verbatim evidence are resolved back to asset
 * ids here. Result is deduplicated and sorted ascending; malformed shapes
 * (empty, non-numeric, uppercase, missing hash) and numbers beyond the long
 * range never leak through - a bogus token simply contributes nothing, it
 * does not fail the read.
 */
public final class PrototypeAnchorCitations {

    /** Exactly the injector's emit form: {@code [img#} digits {@code ]}, tolerant inner whitespace. */
    private static final Pattern TOKEN = Pattern.compile("\\[\\s*img#\\s*(\\d{1,18})\\s*]");

    private PrototypeAnchorCitations() {
    }

    /** Sorted distinct ids cited in the text; empty list for null/blank/no tokens. */
    public static List<Long> parse(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        java.util.TreeSet<Long> ids = new java.util.TreeSet<>();
        Matcher matcher = TOKEN.matcher(text);
        while (matcher.find()) {
            try {
                ids.add(Long.parseLong(matcher.group(1)));
            } catch (NumberFormatException overflow) {
                // beyond long range: a citation this short-lived cannot be
                // an asset id, silently contributes nothing.
            }
        }
        return List.copyOf(ids);
    }
}
