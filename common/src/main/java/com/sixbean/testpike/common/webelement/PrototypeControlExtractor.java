package com.sixbean.testpike.common.webelement;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared parser for the control identifiers named inside a prototype-picture
 * summary card (the shape written by the semantic transcription mode: page
 * name / navigation / field list / operations / validation hints).
 * <p>Single source (R40): the stage-2 prompt bridge's citation checker and
 * the element-ledger prototype candidate writer must agree on what a
 * prototype control is, so the folded patterns live here once instead of a
 * copy per consumer. Pure text, no I/O — deterministic and unit-testable.
 * <p>Three identifier shapes, in pass order:
 * <ul>
 * <li>labelled — a card label word (field/control/input/button/dropdown/
 * checkbox/radio-group/identifier/element) followed by the id;</li>
 * <li>parenthesised — an id right after a human-readable name;</li>
 * <li>camel-shaped — a camelToken standing alone in the line.</li>
 * </ul>
 * Generic action-script words never count: they appear in every draft and
 * would let an unrelated citation silence the checker.
 */
public final class PrototypeControlExtractor {

    /** Words that occur in every action script — never an identifier. */
    public static final Set<String> GENERIC_SCRIPT_WORDS = Set.of(
            "css", "xpath", "name", "type", "value", "text", "input", "click",
            "select", "button", "label", "form", "page", "url", "http", "https",
            "json", "null", "true", "false", "string", "target", "action",
            "description", "chain", "placeholder", "assert", "expect", "verify");

    private static final String LABEL_WORDS =
            "字段|控件|输入框|按钮|下拉框|复选框|单选组|标识|元素";

    /** Lines that put an ASCII identifier right after a control label word. */
    private static final Pattern LABELLED_CONTROL_ID = Pattern.compile(
            "(?:" + LABEL_WORDS + ")[：:]\\s*([A-Za-z][A-Za-z0-9_\\-]{2,})");

    /** Label word captured alongside the id for the labelled shape. */
    private static final Pattern LABELLED_WITH_KIND = Pattern.compile(
            "(" + LABEL_WORDS + ")[：:]\\s*[A-Za-z][A-Za-z0-9_\\-]{2,}");

    /** Identifier in parentheses right after a human-readable name. */
    private static final Pattern PAREN_CONTROL_ID = Pattern.compile(
            "([\\p{IsHan}A-Za-z0-9·]*[^\\s（(\\[])[（(]\\s*([A-Za-z][A-Za-z0-9_\\-]{2,})\\s*[）)]");

    /** Parenthesised identifier only (the whole-text pass of identifiers()). */
    private static final Pattern PAREN_ID = Pattern.compile(
            "[（(]\\s*([A-Za-z][A-Za-z0-9_\\-]{2,})\\s*[）)]");

    /** Camel-shaped identifiers standing alone in a card line. */
    private static final Pattern CAMEL_CONTROL_ID = Pattern.compile(
            "\\b([A-Za-z][a-z][A-Za-z0-9]*[A-Z][A-Za-z0-9]+)\\b");

    private static final Pattern BULLET_PREFIX = Pattern.compile("^\\s*[-*•0-9.、]+\\s*");

    private PrototypeControlExtractor() {
    }

    /**
     * Parse one card body (or any prototype text) into distinct controls,
     * first-seen order, per-line attribution kept: labelled matches first
     * within a line, then parenthesised, then camel-shaped. An identifier
     * matched by several shapes registers once with its richest attribution.
     *
     * @param text card body text (null/blank tolerated)
     * @return distinct controls in scan order, empty when none is named
     */
    public static List<PrototypeControl> extract(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        LinkedHashMap<String, PrototypeControl> seen = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String body = BULLET_PREFIX.matcher(line).replaceFirst("");
            Matcher labelled = LABELLED_WITH_KIND.matcher(body);
            while (labelled.find()) {
                // tail after the label word, minus the colon separator
                String tail = labelled.group().substring(labelled.group(1).length());
                register(seen, new PrototypeControl(
                        tail.replaceFirst("^[：:]\\s*", ""), null, labelled.group(1)));
            }
            Matcher paren = PAREN_CONTROL_ID.matcher(body);
            while (paren.find()) {
                String name = paren.group(1) == null ? null : paren.group(1).strip();
                if (name != null && (name.isEmpty() || "：".equals(name) || ":".equals(name))) {
                    name = null;
                }
                register(seen, new PrototypeControl(paren.group(2), name, null));
            }
            Matcher camel = CAMEL_CONTROL_ID.matcher(body);
            while (camel.find()) {
                register(seen, new PrototypeControl(camel.group(1), null, null));
            }
        }
        return List.copyOf(seen.values());
    }

    /**
     * Just the identifiers of one text, distinct and in first-seen order,
     * read whole-text per pattern pass (labelled pass, parenthesised pass,
     * camel pass) — the byte-compatible shape the citation checker relied on
     * before this fold.
     *
     * @param text any prototype card / segment text (null/blank tolerated)
     * @return distinct identifiers, generic script words excluded
     */
    public static List<String> identifiers(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (Pattern pattern : List.of(LABELLED_CONTROL_ID, PAREN_ID, CAMEL_CONTROL_ID)) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                String id = matcher.group(1);
                if (!GENERIC_SCRIPT_WORDS.contains(id.toLowerCase())) {
                    ids.add(id);
                }
            }
        }
        return List.copyOf(ids);
    }

    private static void register(LinkedHashMap<String, PrototypeControl> seen,
                                 PrototypeControl control) {
        if (control.identifier() == null || control.identifier().isBlank()
                || GENERIC_SCRIPT_WORDS.contains(control.identifier().toLowerCase())) {
            return;
        }
        seen.putIfAbsent(control.identifier(), control);
    }
}
