package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the APP automation dispatch refusals to the localized error contract.
 *
 * The dispatch support raises every rejection with literal copy, so a viewer
 * using the English interface still receives Chinese sentences. Attaching a
 * stable message key makes the workbench render the dictionary entry for the
 * current locale and keeps the Chinese text only as the fallback for keys the
 * dictionary does not carry yet.
 *
 * The support builds each sentence inline (no pass-through helper), so the
 * bare allowance is zero once the family block is in: a new literal refusal
 * without a key fails this suite in the same batch.
 */
public class AppAutoDispatchFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 17;

    private static Path dispatchSupportSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/executor"
                + "/domain/component/AppAutoDispatchSupport.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "AppAutoDispatchSupport source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralDispatchRefusalCarriesAMessageKey() throws IOException {
        Path source = dispatchSupportSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed app-auto dispatch refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " app-auto dispatch refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
