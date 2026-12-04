package com.sixbean.testpike.common.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire contract for the UI-locale component of the generation message
 * : the consumer thread binds this tag before any
 * model call, so generated case prose follows the originating request locale
 * across the broker. Legacy payloads (no locale field) and legacy call-site
 * constructors must keep today's Chinese default — zero wire drift.
 */
class AiGenMessageLocaleWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legacySevenArgShapeCarriesTheChineseDefaultTrack() {
        AiGenMessage message = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null);
        assertEquals("zh-CN", message.locale());
    }

    @Test
    void legacyEightArgGenSeqShapeCarriesTheChineseDefaultTrack() {
        AiGenMessage message = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 3);
        assertEquals("zh-CN", message.locale());
        assertEquals(3, message.genSeq());
    }

    @Test
    void englishTagRidesTheMessageUnchanged() {
        AiGenMessage message = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 0, "en-US");
        assertEquals("en-US", message.locale());
    }

    @Test
    void unsupportedTagNormalisesThroughTheCanonicalDoor() {
        AiGenMessage message = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 0, "fr");
        assertEquals("zh-CN", message.locale());
        AiGenMessage broadEnglish = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 0, "en-GB");
        assertEquals("en-US", broadEnglish.locale());
    }

    @Test
    void jsonRoundTripKeepsTheLocaleAndAbsentFieldStaysDefault() throws Exception {
        AiGenMessage english = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 0, "en-US");
        String json = mapper.writeValueAsString(english);
        assertTrue(json.contains("en-US"), "serialised payload carries the track: " + json);
        AiGenMessage back = mapper.readValue(json, AiGenMessage.class);
        assertEquals("en-US", back.locale());

        String legacyJson = "{\"taskId\":1,\"projectId\":2,\"operatorId\":3,\"taskType\":1,"
                + "\"requirementText\":\"req\",\"requirementId\":null,\"caseId\":null,\"genSeq\":0}";
        AiGenMessage legacy = mapper.readValue(legacyJson, AiGenMessage.class);
        assertEquals("zh-CN", legacy.locale(),
                "an in-flight pre-locale payload keeps the Chinese default");
    }
}
