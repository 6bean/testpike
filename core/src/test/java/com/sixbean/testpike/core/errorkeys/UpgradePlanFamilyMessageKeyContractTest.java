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
 * Pins the upgrade-plan service refusals to the localized error contract:
 * every rejection raised with literal copy must carry a stable message key so
 * the front end renders it in the viewer language instead of the raw server
 * sentence.
 *
 * One site stays unkeyed on purpose: it raises the wave-manifest violation
 * sentence assembled by the shared plan generator, so the literal copy lives
 * in that helper and is tracked by the chain ledger for the follow-up
 * assembler micro-pack. The test still guards it: the pass-through line must
 * not grow an inline literal, otherwise the ratchet silently restarts here.
 */
public class UpgradePlanFamilyMessageKeyContractTest {

    /** Pass-through throw site whose message arrives pre-assembled. */
    private static final int EXPECTED_PASSTHROUGH_SITES = 1;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 25;

    private static Path upgradePlanSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/cluster"
                + "/domain/service/impl/UpgradePlanServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "UpgradePlanServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralUpgradeRefusalCarriesAMessageKey() throws IOException {
        Path source = upgradePlanSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_PASSTHROUGH_SITES, bareSites.size(),
                "unkeyed upgrade refusals must stay limited to the one named "
                        + "pass-through site, add .withMessageKey for new copy: "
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
                        + " upgrade refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
