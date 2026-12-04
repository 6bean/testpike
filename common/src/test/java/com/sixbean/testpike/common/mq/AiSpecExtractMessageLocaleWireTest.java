package com.sixbean.testpike.common.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire contract for the UI-locale component of the channel-B spec-extract
 * message: the consumer thread binds this tag
 * before any model call, so drafted endpoint titles and descriptions follow
 * the originating request locale across the broker. Legacy payloads (no
 * locale field) and the legacy 5-arg constructor must keep today's Chinese
 * default — zero wire drift, same shape as the MockGenMessage precedent
 * (row 14).
 */
class AiSpecExtractMessageLocaleWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legacyFiveArgShapeCarriesTheChineseDefaultTrack() {
        AiSpecExtractMessage message = new AiSpecExtractMessage(1L, 2L, 3L, "hint", "tok");
        assertEquals("zh-CN", message.locale());
    }

    @Test
    void englishTagRidesTheMessageUnchanged() {
        AiSpecExtractMessage message = new AiSpecExtractMessage(1L, 2L, 3L, null, "tok", "en-US");
        assertEquals("en-US", message.locale());
    }

    @Test
    void unsupportedTagNormalisesThroughTheCanonicalDoor() {
        AiSpecExtractMessage french = new AiSpecExtractMessage(1L, 2L, 3L, null, "tok", "fr");
        assertEquals("zh-CN", french.locale());
        AiSpecExtractMessage broadEnglish =
                new AiSpecExtractMessage(1L, 2L, 3L, null, "tok", "en-GB");
        assertEquals("en-US", broadEnglish.locale());
    }

    @Test
    void legacyJsonWithoutTheFieldDecodesToTheChineseDefault() throws Exception {
        String legacyJson = "{\"documentId\":7,\"projectId\":8,\"operatorId\":9,"
                + "\"modelHint\":null,\"publishToken\":\"t\"}";
        AiSpecExtractMessage message = mapper.readValue(legacyJson, AiSpecExtractMessage.class);
        assertEquals("zh-CN", message.locale());
    }

    @Test
    void roundTripKeepsTheEnglishTrack() throws Exception {
        AiSpecExtractMessage sent = new AiSpecExtractMessage(1L, 2L, 3L, null, "tok", "en-US");
        AiSpecExtractMessage received =
                mapper.readValue(mapper.writeValueAsString(sent), AiSpecExtractMessage.class);
        assertEquals("en-US", received.locale());
        assertTrue(received.publishToken().equals("tok"), "token survives unchanged");
    }
}
