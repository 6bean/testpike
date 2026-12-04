package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes the deterministic rows of the variant strategy catalog on one
 * sample pair (question text + expected answer) and returns the rewritten
 * pair as a value object. Every transform is a pure function of its input,
 * so each strategy carries a bidirectional self-test: planted trigger text
 * must change, text without the trigger must stay inert. Model-driven rows
 * (synonym rewrite, multi-language) run on the question-generation job
 * channel instead of here; this engine refuses them explicitly.
 */
@Component
public class DeterministicVariantEngine {

    private static final String JOB_CHANNEL_PHRASE = "question-generation job channel";

    /** Ideographic (full-width) space, U+3000. */
    private static final char FULLWIDTH_SPACE = '\u3000';
    /** Full-width exclamation mark, U+FF01, start of the ASCII full-width block. */
    private static final char FULLWIDTH_EXCLAMATION = '\uff01';
    /** Full-width tilde, U+FF5E, end of the ASCII full-width block. */
    private static final char FULLWIDTH_TILDE = '\uff5e';

    /** Standalone integer tokens: digits not glued to a word character either side. */
    private static final Pattern STANDALONE_INTEGER = Pattern.compile("(?<!\\w)\\d+(?!\\w)");

    private final VariantStrategyCatalog catalog;

    public DeterministicVariantEngine(VariantStrategyCatalog catalog) {
        this.catalog = catalog;
    }

    /**
     * Applies the named strategy to one sample pair.
     *
     * @throws IllegalArgumentException when the code is unknown (message
     *         lists every executable code) or when the code belongs to a
     *         model-driven strategy (message names the job channel)
     */
    public VariantOutcome expand(String strategyCode, String input, String expected) {
        VariantStrategy strategy = catalog.find(strategyCode);
        if (strategy == null) {
            List<String> valid = new ArrayList<>();
            for (VariantStrategy row : catalog.deterministicStrategies()) {
                valid.add(row.code());
            }
            throw new IllegalArgumentException("Unknown variant strategy \"" + strategyCode
                    + "\" -- executable strategies are: " + String.join(", ", valid)
                    + "; register a new code in judge/variant-strategy-catalog.json first");
        }
        if (!strategy.deterministic()) {
            throw new IllegalArgumentException("Variant strategy \"" + strategy.code()
                    + "\" is model-driven and runs on the " + JOB_CHANNEL_PHRASE
                    + " (submit a generation job instead of calling this engine directly)");
        }
        String processor = strategy.processor();
        if ("caseVariant".equals(processor)) {
            return new VariantOutcome(strategyCode, flipAsciiCase(input), flipAsciiCase(expected));
        }
        if ("fullHalfWidth".equals(processor)) {
            return new VariantOutcome(strategyCode, mirrorWidth(input), mirrorWidth(expected));
        }
        if ("formatLayout".equals(processor)) {
            return new VariantOutcome(strategyCode, collapseLayout(input), collapseLayout(expected));
        }
        if ("boundaryShift".equals(processor)) {
            int offset = parseOffset(strategy);
            return new VariantOutcome(strategyCode, shiftIntegers(input, offset),
                    shiftIntegers(expected, offset));
        }
        throw new IllegalArgumentException("Variant strategy \"" + strategy.code()
                + "\" references the processor \"" + processor
                + "\" which this engine does not implement; register an executable"
                + " deterministic processor or remove the row from the catalog");
    }

    /** Swaps upper and lower case of ASCII letters; every other character passes through. */
    static String flipAsciiCase(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                out.append((char) (c + ('a' - 'A')));
            } else if (c >= 'a' && c <= 'z') {
                out.append((char) (c - ('a' - 'A')));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Mirrors half-width ASCII printable characters (including the space)
     * into their full-width forms and folds full-width forms back to
     * half-width, one pass per character, so applying the strategy twice
     * restores the original text. CJK ideographs are untouched.
     */
    static String mirrorWidth(String text) {
        if (text == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                out.append(FULLWIDTH_SPACE);
            } else if (c >= '!' && c <= '~') {
                out.append((char) (FULLWIDTH_EXCLAMATION + (c - '!')));
            } else if (c == FULLWIDTH_SPACE) {
                out.append(' ');
            } else if (c >= FULLWIDTH_EXCLAMATION && c <= FULLWIDTH_TILDE) {
                out.append((char) ('!' + (c - FULLWIDTH_EXCLAMATION)));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** Collapses every whitespace run (spaces, tabs, line breaks) into one space and trims. */
    static String collapseLayout(String text) {
        if (text == null) {
            return null;
        }
        return text.trim().replaceAll("\\s+", " ");
    }

    /**
     * Adds {@code offset} to every standalone integer (digits not glued to
     * a letter or another word character on either side), leaving embedded
     * digits such as utf8 untouched. Applying the same offset to the
     * question and the expected answer keeps numeric boundaries consistent.
     */
    static String shiftIntegers(String text, int offset) {
        if (text == null) {
            return null;
        }
        Matcher matcher = STANDALONE_INTEGER.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (matcher.find()) {
            long shifted = Long.parseLong(matcher.group()) + offset;
            matcher.appendReplacement(out, Matcher.quoteReplacement(String.valueOf(shifted)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static int parseOffset(VariantStrategy strategy) {
        Object raw = strategy.params().get("integerOffset");
        if (raw == null) {
            return 1;
        }
        try {
            return Integer.parseInt(String.valueOf(raw));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Variant strategy \"" + strategy.code()
                    + "\" has an invalid integerOffset \"" + raw
                    + "\" -- the catalog value must be a whole number");
        }
    }
}
