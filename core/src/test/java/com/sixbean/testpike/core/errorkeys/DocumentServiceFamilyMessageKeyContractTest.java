package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the document service refusals to the localized error contract: every
 * rejection raised with literal copy must carry a stable message key so the
 * front end renders it in the viewer language instead of the raw server
 * sentence.
 *
 * A new literal refusal without a key fails this suite in the same batch.
 */
public class DocumentServiceFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 25;

    private static Path documentSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/document"
                + "/domain/service/impl/DocumentServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "DocumentServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralDocumentRefusalCarriesAMessageKey() throws IOException {
        Path source = documentSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed document refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " document refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
