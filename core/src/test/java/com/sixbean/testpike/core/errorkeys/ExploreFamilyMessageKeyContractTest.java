package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the autonomous-exploration refusals to the localized error contract.
 *
 * Every refusal raised with literal copy in the exploration service must carry
 * a stable message key so the workbench renders it in the viewer language and
 * keeps the Chinese sentence only as the fallback for dictionary misses.
 *
 * The service builds each sentence inline (no pass-through helpers), so the
 * bare allowance is zero once the family block is in: a new literal refusal
 * without a key fails this suite in the same batch.
 */
public class ExploreFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 18;

    private static Path explorationSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/explore"
                + "/domain/service/impl/ExploreServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "ExploreServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralExplorationRefusalCarriesAMessageKey() throws IOException {
        Path source = explorationSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed exploration refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " exploration refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
