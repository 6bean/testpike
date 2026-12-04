package com.sixbean.testpike.core.cases.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.errorkeys.MessageKeyThrowScan;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the case-service family to the localized error contract: every refusal
 * raised by {@code CaseServiceImpl} must carry a stable message key so the
 * front end renders it in the viewer's language instead of the raw server
 * sentence.
 *
 * A bare {@code throw new ServiceException("...")} without
 * {@code withMessageKey} is a hard failure. The scan counts itself as a
 * tripwire so a broken walker can never report a false all-covered verdict,
 * and the walker is shared with the other family contract tests (one scan
 * implementation for the whole suite).
 */
public class CaseFamilyMessageKeyContractTest {

    /** Full inventory of the case service: 44 CJK literals plus 1 dynamic site. */
    private static final int EXPECTED_KEYED_SITES = 45;

    private static Path caseService() {
        Path direct = Path.of(
                "src/main/java/com/sixbean/testpike/core/cases/domain/service/CaseServiceImpl.java");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path fromRoot = Path.of("core").resolve(direct);
        assertTrue(Files.isRegularFile(fromRoot),
                "CaseServiceImpl source not found from " + Path.of("").toAbsolutePath());
        return fromRoot;
    }

    @Test
    public void everyCaseRefusalCarriesAMessageKey() throws IOException {
        List<String> entries = MessageKeyThrowScan.scan(List.of(caseService()));
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(0, bareSites.size(),
                "unkeyed case refusals must stay zero, fix by adding .withMessageKey: "
                        + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " case refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
