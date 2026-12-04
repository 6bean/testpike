package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the execution-task service refusals to the localized error contract:
 * every refusal whose message is literal copy must carry a stable message key
 * so the front end renders it in the viewer language instead of the raw
 * server sentence.
 *
 * Three pass-through sites remain unkeyed on purpose: they raise messages
 * assembled by shared precheck helpers, so the literal copy lives in those
 * helpers and is tracked by the chain ledger for the follow-up precheck
 * micro-pack. The test still guards them: a pass-through line must not gain
 * an inline literal, otherwise the ratchet silently restarts here.
 */
public class ExecTaskFamilyMessageKeyContractTest {

    /** Pass-through throw sites whose message arrives pre-assembled. */
    private static final int EXPECTED_PASSTHROUGH_SITES = 3;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 42;

    private static Path execTaskSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/executor"
                + "/domain/service/ExecTaskServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "ExecTaskServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralExecRefusalCarriesAMessageKey() throws IOException {
        Path source = execTaskSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_PASSTHROUGH_SITES, bareSites.size(),
                "unkeyed exec refusals must stay limited to the three named "
                        + "pass-through sites, add .withMessageKey for new copy: "
                        + String.join("\n", bareSites));
        List<String> lines = Files.readAllLines(source);
        for (String site : bareSites) {
            int line = Integer.parseInt(site.substring(site.lastIndexOf(':') + 1));
            String text = lines.get(line - 1);
            assertFalse(text.contains("ServiceException(\""),
                    "pass-through site " + site + " must not grow an inline literal: " + text);
        }
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " exec refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
