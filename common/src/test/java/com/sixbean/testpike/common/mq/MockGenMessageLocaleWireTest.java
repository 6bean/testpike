package com.sixbean.testpike.common.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire contract for the UI-locale component of the mock-draft message
 * : the consumer thread binds this tag before any
 * model call, so drafted rule names and scenario prose follow the originating
 * request locale across the broker. Legacy payloads (no locale field) and the
 * legacy 6-arg constructor must keep today's Chinese default — zero wire
 * drift, same shape as the AiGenMessage precedent.
 */
class MockGenMessageLocaleWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legacySixArgShapeCarriesTheChineseDefaultTrack() {
        MockGenMessage message = new MockGenMessage(1L, 2L, 3L, "nl-stub", 4L, "tok");
        assertEquals("zh-CN", message.locale());
    }

    @Test
    void englishTagRidesTheMessageUnchanged() {
        MockGenMessage message = new MockGenMessage(1L, 2L, 3L, "nl-stub", 4L, "tok", "en-US");
        assertEquals("en-US", message.locale());
    }

    @Test
    void unsupportedTagNormalisesThroughTheCanonicalDoor() {
        MockGenMessage french = new MockGenMessage(1L, 2L, 3L, "nl-stub", 4L, "tok", "fr");
        assertEquals("zh-CN", french.locale());
        MockGenMessage broadEnglish =
                new MockGenMessage(1L, 2L, 3L, "nl-stub", 4L, "tok", "en-GB");
        assertEquals("en-US", broadEnglish.locale());
    }

    @Test
    void jsonRoundTripKeepsTheLocaleAndAbsentFieldStaysDefault() throws Exception {
        MockGenMessage english = new MockGenMessage(1L, 2L, 3L, "spec-sync", 4L, "tok", "en-US");
        String json = mapper.writeValueAsString(english);
        assertTrue(json.contains("en-US"), "serialised payload carries the track: " + json);
        MockGenMessage back = mapper.readValue(json, MockGenMessage.class);
        assertEquals("en-US", back.locale());

        String legacyJson = "{\"jobId\":1,\"spaceId\":2,\"projectId\":3,\"jobType\":\"nl-stub\","
                + "\"operatorId\":4,\"publishToken\":\"tok\"}";
        MockGenMessage legacy = mapper.readValue(legacyJson, MockGenMessage.class);
        assertEquals("zh-CN", legacy.locale(),
                "an in-flight pre-locale payload keeps the Chinese default");
    }
}
