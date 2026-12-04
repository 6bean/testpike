package com.sixbean.testpike.core.aichat.domain.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.errorkeys.MessageKeyThrowScan;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the write-gate family of the AI chat domain to the localized error
 * contract: every refusal raised by the confirmation service, the
 * confirmation ticket store, the frame gate and the undo service must carry
 * a stable message key so the front end renders it in the viewer's language.
 *
 * A bare {@code throw new ServiceException("...")} without
 * {@code withMessageKey} is a hard failure: the api-layer choke point can
 * only fall back to the raw server sentence, which is what the copy
 * localization work removes. The scan counts itself as a tripwire so a
 * broken walker can never report a false "all covered" verdict. The walker
 * itself lives in {@link MessageKeyThrowScan}, shared with the other family
 * contract tests.
 */
public class GateFamilyMessageKeyContractTest {

    /** Inventory of the write-gate keying round (39 sites, two ternary sites split). */
    private static final int EXPECTED_KEYED_SITES = 42;

    private static List<Path> gateFiles() {
        Path base = MessageKeyThrowScan.aichatBase();
        List<Path> files = List.of(
                base.resolve("service/impl/DraftConfirmationServiceImpl.java"),
                base.resolve("component/DraftConfirmTokenStore.java"),
                base.resolve("service/impl/ChatFrameServiceImpl.java"),
                base.resolve("service/impl/UndoCaseDraftServiceImpl.java"));
        for (Path file : files) {
            assertTrue(Files.isRegularFile(file), "gate family source missing: " + file);
        }
        return files;
    }

    @Test
    public void everyGateRefusalCarriesAMessageKey() throws IOException {
        List<String> entries = MessageKeyThrowScan.scan(gateFiles());
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(0, bareSites.size(),
                "unkeyed write-gate refusals must stay zero, fix by adding .withMessageKey: "
                        + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " keyed gate refusals, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
