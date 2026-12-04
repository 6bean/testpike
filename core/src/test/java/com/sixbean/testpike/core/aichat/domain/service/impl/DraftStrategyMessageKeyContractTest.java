package com.sixbean.testpike.core.aichat.domain.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Pins the draft-strategy confirmation-gate family to the localized error
 * contract: every refusal raised by a draft strategy must carry a stable
 * message key so the front end can render it in the viewer's language.
 *
 * A bare {@code throw new ServiceException("...")} without
 * {@code withMessageKey} is a hard failure: the api-layer choke point can
 * only fall back to the raw server sentence, which is what the copy
 * localization work removes. The scan counts itself as a tripwire so a
 * broken walker can never report a false "all covered" verdict.
 */
public class DraftStrategyMessageKeyContractTest {

    private static final Pattern THROW_RE =
            Pattern.compile("throw\\s+new\\s+ServiceException\\s*\\(");
    private static final int EXPECTED_KEYED_SITES = 87;

    /** Index of the ')' matching the '(' at {@code open}. String-aware, skips escapes. */
    private static int constructorClose(String src, int open) {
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

    private static Path implDir() {
        Path direct = Path.of("src/main/java/com/sixbean/testpike/core/aichat/domain/service/impl");
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path fromRoot = Path.of("core").resolve(direct);
        assertTrue(Files.isDirectory(fromRoot), "draft strategy source directory not found from "
                + Path.of("").toAbsolutePath());
        return fromRoot;
    }

    @Test
    public void everyDraftStrategyRefusalCarriesAMessageKey() throws IOException {
        List<Path> targets = new ArrayList<>();
        try (var stream = Files.list(implDir())) {
            stream.filter(p -> p.getFileName().toString().endsWith("DraftStrategy.java")
                            || p.getFileName().toString().equals("SystemDraftServiceImpl.java"))
                    .sorted()
                    .forEach(targets::add);
        }
        assertEquals(29, targets.size(),
                "the draft strategy file set changed (was inventoried at 29 files)");

        List<String> bareSites = new ArrayList<>();
        int keyedCount = 0;
        for (Path file : targets) {
            String src = Files.readString(file, StandardCharsets.UTF_8);
            Matcher throwM = THROW_RE.matcher(src);
            while (throwM.find()) {
                int close = constructorClose(src, throwM.end() - 1);
                int j = close + 1;
                while (j < src.length() && Character.isWhitespace(src.charAt(j))) {
                    j++;
                }
                if (src.startsWith(".withMessageKey(", j)) {
                    keyedCount++;
                } else {
                    int line = 1 + (int) src.substring(0, throwM.start()).chars().filter(c -> c == '\n').count();
                    bareSites.add(file.getFileName() + ":" + line);
                }
            }
        }
        assertEquals(0, bareSites.size(),
                "unkeyed draft refusals must stay zero, fix by adding .withMessageKey: "
                        + bareSites);
        assertTrue(keyedCount >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " keyed draft refusals, found " + keyedCount
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
