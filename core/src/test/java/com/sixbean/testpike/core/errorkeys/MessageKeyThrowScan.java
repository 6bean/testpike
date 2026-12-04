package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared walker for the AI chat message-key contract tests.
 *
 * Walks every {@code throw new ServiceException(...)} constructor in the
 * given sources and reports whether the refusal is localized: a call
 * immediately followed by {@code .withMessageKey(...)} counts as keyed,
 * anything else is a bare site. One walker is shared by every family
 * contract test so a scan defect can never make two tests disagree on the
 * same tree, and a second family test never copies the traversal logic.
 */
public final class MessageKeyThrowScan {

    /** Marker entry for a throw site that already carries a message key. */
    public static final String KEYED = "keyed";

    private static final Pattern THROW_RE =
            Pattern.compile("throw\\s+new\\s+ServiceException\\s*\\(");

    private MessageKeyThrowScan() {
    }

    /** Resolve the aichat source root from either the module or the repo cwd. */
    public static Path aichatBase() {
        Path direct = Path.of("src/main/java/com/sixbean/testpike/core/aichat/domain");
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path fromRoot = Path.of("core").resolve(direct);
        assertTrue(Files.isDirectory(fromRoot), "aichat source directory not found from "
                + Path.of("").toAbsolutePath());
        return fromRoot;
    }

    /** Index of the ')' matching the '(' at {@code open}. String-aware, skips escapes. */
    static int constructorClose(String src, int open) {
        int depth = 0;
        int i = open;
        boolean inStr = false;
        while (i < src.length()) {
            char ch = src.charAt(i);
            if (inStr) {
                if (ch == '\\') {
                    i += 2;
                    continue;
                }
                if (ch == '"') {
                    inStr = false;
                }
            } else if (ch == '"') {
                inStr = true;
            } else if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return -1;
    }

    /**
     * One entry per throw site in the given files: {@link #KEYED} when the
     * constructor call is followed by {@code .withMessageKey}, otherwise
     * {@code "<file>:<line>"} naming the unlocalized bare site.
     */
    public static List<String> scan(List<Path> files) throws IOException {
        List<String> entries = new ArrayList<>();
        for (Path file : files) {
            String src = Files.readString(file, StandardCharsets.UTF_8);
            Matcher throwM = THROW_RE.matcher(src);
            while (throwM.find()) {
                int close = constructorClose(src, throwM.end() - 1);
                int j = close + 1;
                while (j < src.length() && Character.isWhitespace(src.charAt(j))) {
                    j++;
                }
                if (src.startsWith(".withMessageKey(", j)) {
                    entries.add(KEYED);
                } else {
                    int line = 1 + (int) src.substring(0, throwM.start())
                            .chars().filter(c -> c == '\n').count();
                    entries.add(file.getFileName() + ":" + line);
                }
            }
        }
        return entries;
    }

    /** Bare (unkeyed) entries of a scan result. */
    public static List<String> bareSites(List<String> entries) {
        List<String> bare = new ArrayList<>();
        for (String entry : entries) {
            if (!KEYED.equals(entry)) {
                bare.add(entry);
            }
        }
        return bare;
    }
}
