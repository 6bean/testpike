package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the document-extraction service refusals to the localized error
 * contract: every rejection raised with literal copy must carry a stable
 * message key so the front end renders it in the viewer language instead of
 * the raw server sentence.
 *
 * The stale write-back pair flows through a single helper that now returns a
 * keyed exception; the helper branches are covered by four dedicated keys and
 * stay inside this contract. A new literal refusal without a key fails this
 * suite in the same batch.
 */
public class DocumentExtractionFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 21;

    private static Path extractionSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/document"
                + "/domain/service/impl/DocumentExtractionServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "DocumentExtractionServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralExtractionRefusalCarriesAMessageKey() throws IOException {
        Path source = extractionSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed document extraction refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " extraction refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
