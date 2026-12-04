package com.sixbean.testpike.aiservice.repair.domain.component;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.MissingResourceException;

/**
 * Wording of the clarification card the script-repair loop lands when an exit
 * needs the operator to choose the next move. The bundle keeps the zh-first
 * sentence and its English mirror; the loop only names the exit, so no exit
 * assembles a sentence of its own.
 */
public final class RepairAskCatalog {

    /** Shared bundle of this domain's clarification cards. */
    public static final String BUNDLE = "locales.repair-ask";

    /** A card carries two to four options; a missing slot ends the scan. */
    private static final int MAX_OPTIONS = 4;

    private static final String PREFIX = "ask.";

    private RepairAskCatalog() {
    }

    /** Ledger note of the exit (keeps the original ending, never a pass). */
    public static String note(String askKey, Object... args) {
        return LocaleBundleText.text(LocaleContextHolder.getLocale(), BUNDLE,
                PREFIX + askKey + ".note", args);
    }

    /** Card question of the exit. */
    public static String question(String askKey, Object... args) {
        return LocaleBundleText.text(LocaleContextHolder.getLocale(), BUNDLE,
                PREFIX + askKey + ".question", args);
    }

    /** Card options of the exit, in bundle order (2-4 non-blank entries). */
    public static List<String> options(String askKey) {
        List<String> options = new ArrayList<>();
        for (int i = 1; i <= MAX_OPTIONS; i++) {
            try {
                options.add(LocaleBundleText.text(LocaleContextHolder.getLocale(), BUNDLE,
                        PREFIX + askKey + ".option" + i));
            } catch (MissingResourceException absent) {
                break;
            }
        }
        return options;
    }
}
