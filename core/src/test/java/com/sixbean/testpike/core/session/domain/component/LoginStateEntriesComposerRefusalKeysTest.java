package com.sixbean.testpike.core.session.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.session.api.dto.CaptureCommittedEntry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * When the captured rows cannot be serialised the ledger registration must
 * refuse with a stable message key plus the state name, so the page can name
 * the row the reader has to capture again instead of showing a bare sentence.
 */
class LoginStateEntriesComposerRefusalKeysTest {

    private final LoginStateEntriesComposer composer = new LoginStateEntriesComposer(rows -> {
        throw new IOException("writer unavailable");
    });

    @Test
    void unserialisableEntriesCarryKeyAndStateName() {
        List<CaptureCommittedEntry> entries = List.of(
                new CaptureCommittedEntry("cookie", "sid", "https://example.com", "v1", null),
                new CaptureCommittedEntry("cookie", "uid", "https://example.com", "v2", null));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> composer.compose("nightly account", "cookie", null, entries,
                        List.of("https://example.com"), "captured"));

        assertEquals("session.ledger.entries_unserializable", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"nightly account"}, refusal.getParams());
    }
}
