package com.sixbean.testpike.core.batch.domain.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.errorkeys.MessageKeyThrowScan;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the batch-service family to the localized error contract: every
 * refusal raised by {@code BatchServiceImpl} must carry a stable message key
 * so the front end renders it in the viewer's language instead of the raw
 * server sentence.
 *
 * A bare {@code throw new ServiceException("...")} without
 * {@code withMessageKey} is a hard failure. The scan counts itself as a
 * tripwire so a broken walker can never report a false all-covered verdict,
 * and the walker is shared with the other family contract tests (one scan
 * implementation for the whole suite).
 */
public class BatchFamilyMessageKeyContractTest {

    /** Full inventory of the batch service: 50 CJK literals plus 5 dynamic sites. */
    private static final int EXPECTED_KEYED_SITES = 55;

    private static Path batchService() {
        Path direct = Path.of(
                "src/main/java/com/sixbean/testpike/core/batch/domain/service/impl/BatchServiceImpl.java");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path fromRoot = Path.of("core").resolve(direct);
        assertTrue(Files.isRegularFile(fromRoot),
                "BatchServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRoot;
    }

    @Test
    public void everyBatchRefusalCarriesAMessageKey() throws IOException {
        List<String> entries = MessageKeyThrowScan.scan(List.of(batchService()));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(0, bareSites.size(),
                "unkeyed batch refusals must stay zero, fix by adding .withMessageKey: "
                        + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " batch refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
