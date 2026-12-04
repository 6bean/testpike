package com.sixbean.testpike.aiservice.support;

import com.sixbean.testpike.common.config.LocaleThreadScope;

import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Single-source locale-clause probe for ai-service prompt-head tests (R40:
 * the clause counter and the bind-then-assemble pair were copied verbatim
 * across three sibling locale-clause suites, so a clause-wording change had
 * to be written three times). Tests keep only their own service wiring and
 * expected track wording here; the probe never asserts, so each suite still
 * owns its failure message.
 */
public final class LocaleClauseProbe {

    /** Literal marker the shared output-language directive always starts with. */
    private static final String CLAUSE_MARKER = "Output language:";

    private LocaleClauseProbe() {
    }

    /**
     * Counts how many output-language clauses an assembled prompt head carries
     * (the seam contract is: exactly one per assembly, never zero, never two).
     */
    public static int clauseCount(String head) {
        int count = 0;
        for (int i = head.indexOf(CLAUSE_MARKER); i >= 0;
                i = head.indexOf(CLAUSE_MARKER, i + 1)) {
            count++;
        }
        return count;
    }

    /**
     * Assembles a prompt head while the thread locale is bound to the given
     * tag (null = unbound, exercising the default track), then releases the
     * scope so no locale leaks across test threads.
     */
    public static String headBoundTo(String localeTag, Supplier<String> assembly) {
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(localeTag)) {
            return assembly.get();
        }
    }

    /**
     * Seam contract in one call: the head carries the output-language clause
     * exactly once and that clause sits on the expected language track.
     */
    public static void assertExactlyOneClause(String head, String trackFragment) {
        assertEquals(1, clauseCount(head), "clause exactly once: " + head);
        assertTrue(head.contains(trackFragment), "expected track " + trackFragment + ": " + head);
    }

    /** Clause wording of the English answer track. */
    public static final String ENGLISH_TRACK = "in English (en-US)";

    /** Clause wording of the Chinese answer track (also the factory default). */
    public static final String CHINESE_TRACK = "in Chinese (zh-CN)";
}
