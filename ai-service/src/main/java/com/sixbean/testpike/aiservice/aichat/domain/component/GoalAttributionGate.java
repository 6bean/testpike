package com.sixbean.testpike.aiservice.aichat.domain.component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Goal-lifecycle attribution gate (behaviour kernel round-2 item 1): the
 * ledger's reverse guardrail. Every final answer self-reports, on its own
 * autonomous continuation loop reads that verdict through {@link #parse}
 * and decides whether an open ledger may be carried into the next answer:
 * stored trace; a missing declaration loads nothing at all — the fail-safe
 * direction the ruling pins (prefer losing continuity over polluting
 * correctness).
 * <p>Same governance shape as the goal-echo family: an operator-tunable
 * published clause row with the built-in constant as the conservative
 * fallback, assembled always-on since the R87-C retirement removed the
 * governance key read (the clause and the carry guard now ride every dialog
 * turn without an off path; the honest template-read degradation stays).
 */
public final class GoalAttributionGate {

    /** Template family carrying the operator-tuned attribution wording. */
    public static final String TEMPLATE_NAME = "chat-goal-attribution-directives";

    /** Template domain of this family (shared with the behaviour directives). */
    public static final String TEMPLATE_DOMAIN = ChatBehaviorDirectives.TEMPLATE_DOMAIN;

    /** Published bucket status for the row lookup. */
    public static final int PUBLISHED_STATUS = ChatBehaviorDirectives.PUBLISHED_STATUS;

    /** Built-in conservative clause when no published row carries text. */
    public static final String CLAUSE =
            "Every final answer self-reports its goal attribution as exactly one line, written verbatim as "
                    + "「【目标归属】续旧」 (carry on) or 「【目标归属】开新：<one sentence stating the new goal>」. " // no-cjk-keep: protocol frame tokens the model must reproduce and FRAME_LINE parses
                    + "Place the line right after the goal-echo line, or as the first body line when this round "
                    + "carried no echo line. Choose the carry-on frame while this turn still advances one of the "
                    + "session's unfinished ledger goals (including a plan drafted for it this round); choose the "
                    + "new-goal frame when the answer is unrelated to unfinished ledger goals (topic switch, new "
                    + "task) or the session never had a ledger goal. The declaration occupies that single line; "
                    + "start the body on the next line.";

    /** Line-anchored frame shape: the marker plus one of the two declarations. */
    private static final Pattern FRAME_LINE =
            Pattern.compile("\\s*【目标归属】\\s*[:：]?\\s*(续旧|开新).*"); // no-cjk-keep: parses the emitted frame tokens; both sides of this contract pin the same literals

    private GoalAttributionGate() {
    }

    /**
     * Verdict of one final answer: the first line carrying a well-formed
     * attribution frame wins; prose without the line shape never counts, and
     * null/blank answers parse to FRAME_MISSING (the fail-safe reading).
     */
    public static GoalAttributionFrame parse(String answer) {
        if (answer == null || answer.isBlank()) {
            return GoalAttributionFrame.FRAME_MISSING;
        }
        for (String line : answer.lines().toList()) {
            Matcher matcher = FRAME_LINE.matcher(line);
            if (matcher.matches()) {
                return "续旧".equals(matcher.group(1)) // no-cjk-keep: comparison against the parsed frame token
                        ? GoalAttributionFrame.CONTINUE_OLD
                        : GoalAttributionFrame.OPEN_NEW;
            }
        }
        return GoalAttributionFrame.FRAME_MISSING;
    }

    /**
     * Clause-group text for the system head: the published row content when
     * it carries text, otherwise the built-in conservative clause.
     */
    public static String headClause(String publishedContent) {
        return publishedContent == null || publishedContent.isBlank()
                ? CLAUSE : publishedContent;
    }
}
