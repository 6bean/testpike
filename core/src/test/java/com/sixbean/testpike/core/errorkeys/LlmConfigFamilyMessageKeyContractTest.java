package com.sixbean.testpike.core.errorkeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins every LLM-config refusal to the localized error contract: each
 * rejection raised with literal copy must carry a stable message key so the
 * front end renders it in the viewer language instead of the raw server
 * sentence.
 *
 * The file mixes Chinese and English fallback sentences; both families count
 * here because an English-only literal is still invisible to the Chinese
 * dictionary path. A new literal refusal without a key fails this suite in
 * the same batch.
 */
public class LlmConfigFamilyMessageKeyContractTest {

    /** Bare (unkeyed) sites tolerated after keying. */
    private static final int EXPECTED_BARE_SITES = 0;

    /** Probe self-check: the scanner must keep walking this whole file. */
    private static final int EXPECTED_TOTAL_SITES = 27;

    private static Path llmConfigSource() {
        Path relative = Path.of("src/main/java/com/sixbean/testpike/core/llmconfig"
                + "/domain/service/impl/LlmConfigServiceImpl.java");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path fromRepoRoot = Path.of("core").resolve(relative);
        assertTrue(Files.isRegularFile(fromRepoRoot),
                "LlmConfigServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRepoRoot;
    }

    @Test
    public void everyLiteralLlmConfigRefusalCarriesAMessageKey() throws IOException {
        Path source = llmConfigSource();
        List<String> entries = MessageKeyThrowScan.scan(List.of(source));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(EXPECTED_BARE_SITES, bareSites.size(),
                "unkeyed LLM config refusals are not tolerated, add .withMessageKey for "
                        + "every literal copy: " + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_TOTAL_SITES,
                "probe self-check: expected at least " + EXPECTED_TOTAL_SITES
                        + " LLM config refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
