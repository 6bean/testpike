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
 * Pins the chat-service family of the AI chat domain to the localized error
 * contract: every refusal raised by the chat session, evolution proposal,
 * chat document, share and usage-attribution services must carry a stable
 * message key so the front end renders it in the viewer's language.
 *
 * A bare {@code throw new ServiceException("...")} without
 * {@code withMessageKey} is a hard failure: the api-layer choke point can
 * only fall back to the raw server sentence, which is what the copy
 * localization work removes. The scan counts itself as a tripwire so a
 * broken walker can never report a false "all covered" verdict.
 */
public class ChatFamilyMessageKeyContractTest {

    /** Inventory of the second keying round: 12+11+8+7+4 English refusal sites. */
    private static final int EXPECTED_KEYED_SITES = 42;

    private static List<Path> chatFiles() {
        Path base = MessageKeyThrowScan.aichatBase();
        List<Path> files = List.of(
                base.resolve("service/impl/ChatSessionServiceImpl.java"),
                base.resolve("service/impl/EvolutionProposalServiceImpl.java"),
                base.resolve("service/impl/ChatDocServiceImpl.java"),
                base.resolve("service/impl/ChatShareServiceImpl.java"),
                base.resolve("service/impl/ChatUsageAttributionServiceImpl.java"));
        for (Path file : files) {
            assertTrue(Files.isRegularFile(file), "chat family source missing: " + file);
        }
        return files;
    }

    @Test
    public void everyChatRefusalCarriesAMessageKey() throws IOException {
        List<String> entries = MessageKeyThrowScan.scan(chatFiles());
        List<String> bareSites = MessageKeyThrowScan.bareSites(entries);
        assertEquals(0, bareSites.size(),
                "unkeyed chat-service refusals must stay zero, fix by adding .withMessageKey: "
                        + String.join("\n", bareSites));
        assertTrue(entries.size() >= EXPECTED_KEYED_SITES,
                "probe self-check: expected at least " + EXPECTED_KEYED_SITES
                        + " chat refusal sites scanned, found " + entries.size()
                        + " (a shrinking scan means the walker or the file set broke)");
    }
}
