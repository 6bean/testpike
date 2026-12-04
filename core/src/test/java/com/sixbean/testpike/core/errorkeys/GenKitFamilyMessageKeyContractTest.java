package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the GenKit helper family (shared layer in the common module) to the
 * localized error contract: every refusal raised by {@code GenKit} must carry
 * a stable message key so the front end renders it in the viewer language
 * instead of the raw server sentence.
 *
 * The test lives next to the shared throw scanner (single scan implementation
 * for the whole suite, duplication gate rule) even though the scanned source
 * sits in the common module; the scanner walks plain source text, so no
 * cross-module test dependency is needed.
 */
public class GenKitFamilyMessageKeyContractTest {

    /** Full inventory of GenKit refusals at the time of keying. */
    private static final int EXPECTED_KEYED_SITES = 45;

    private static Path genKitSource() {
        Path relative = Path.of(
                "src/main/java/com/sixbean/testpike/common/genkit/GenKit.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromCoreDir = Path.of("../common").resolve(relative);
        if (Files.isRegularFile(fromCoreDir)) {
            return fromCoreDir;
        }
        Path fromRepoRoot = Path.of("common").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "GenKit source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyGenKitRefusalCarriesAMessageKey() throws IOException {
        List<String> entries = MessageKeyThrowScan.scan(List.of(genKitSource()));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(0, bareSites.size(),
                "unkeyed genkit refusals must stay zero, fix by adding .withMessageKey: "
                        + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " genkit refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
