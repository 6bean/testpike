package com.sixbean.testpike.core.mock.api.controller;

import com.sixbean.testpike.common.config.LocaleThreadScope;
import com.sixbean.testpike.common.mq.MockGenMessage;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobInfo;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Publish-gate locale carry for the mock-draft dispatch
 * The drafting request's UI locale is stamped onto the outgoing
 * message from the controller thread, so the drafted prose follows the
 * originating request track across the broker. A thread with no explicit UI
 * locale keeps today's Chinese default — zero drift for existing callers.
 */
class MockAiJobLocaleCarryTest {

    private static MockAiJobInfo queuedJob() {
        return new MockAiJobInfo(77L, 88L, "nl-stub", "queued", "{}", null,
                null, null, LocalDateTime.now(), LocalDateTime.now());
    }

    @Test
    void englishRequestThreadStampsTheEnglishTrack() {
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            MockGenMessage message = MockAiJobInternalController.messageFor(queuedJob(), 9L, 4L);
            assertEquals("en-US", message.locale());
        }
    }

    @Test
    void unboundThreadMirrorsItsOwnTrackThroughTheCanonicalDoor() {
        // No explicit UI locale bound: the message must carry whatever track
        // the controller thread holds, normalised through the same canonical
        // door as every other component (JVM default may be a broad tag like
        // "en" that the door maps to "en-US" — no fixed literal here).
        String preTag = LocaleContextHolder.getLocale().toLanguageTag();
        MockGenMessage message = MockAiJobInternalController.messageFor(queuedJob(), 9L, 4L);
        assertEquals(com.sixbean.testpike.common.config.XLocaleResolver
                .normalizeTag(preTag), message.locale());
    }
}
