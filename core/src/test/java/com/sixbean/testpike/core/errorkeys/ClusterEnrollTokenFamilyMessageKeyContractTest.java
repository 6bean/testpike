package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the enrollment-token service refusals to the localized error contract:
 * every refusal raised with literal copy must carry a stable message key so
 * the front end renders it in the viewer language instead of the raw server
 * sentence.
 *
 * The whole service builds its messages inline (no pass-through sites), so
 * the bare allowance is zero once the family block is in. A new literal
 * refusal without a key fails this suite in the same batch.
 */
public class ClusterEnrollTokenFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 22;

    private static Path enrollTokenSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/cluster"
                + "/domain/service/impl/ClusterEnrollTokenServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "ClusterEnrollTokenServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralEnrollTokenRefusalCarriesAMessageKey() throws IOException {
        Path source = enrollTokenSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed enrollment-token refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " enrollment-token refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
