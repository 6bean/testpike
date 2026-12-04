package com.sixbean.testpike.aiservice.vision.domain.component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the prompt bodies out of a seed migration for tests that pin what a
 * family row actually ships.
 *
 * <p>Several vision families keep their wording inside a dollar-quoted SQL
 * literal, so tests that check the shipped text parse the same construct. This
 * class is the single implementation of that parse: a test never carries its
 * own copy, so a change of the seed format is made once.
 */
public final class VisionSeedSqlBodies {

    private static final Pattern DOLLAR_QUOTED = Pattern.compile("\\$\\$(.*?)\\$\\$", Pattern.DOTALL);

    private VisionSeedSqlBodies() {
    }

    /** Every dollar-quoted body of the given seed text, in file order. */
    public static List<String> dollarQuotedBodies(String sql) {
        List<String> bodies = new ArrayList<>();
        Matcher matcher = DOLLAR_QUOTED.matcher(sql);
        while (matcher.find()) {
            bodies.add(matcher.group(1));
        }
        return bodies;
    }
}
