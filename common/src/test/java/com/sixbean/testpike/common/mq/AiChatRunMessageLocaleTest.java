package com.sixbean.testpike.common.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Run-message locale channel : the UI locale that opened the turn must
 * survive the MQ hop, because an HTTP header physically cannot cross the
 * broker and the consumer thread answers in the wrong language otherwise.
 * Normalisation reuses the single entry rule (an "en" tag selects the
 * en-US track, anything missing, blank or unsupported keeps the Chinese
 * default), and every pre-locale wire shape normalises to that default so
 * old payloads deserialise unchanged.
 */
class AiChatRunMessageLocaleTest {

    @Test
    void legacyWireShapesNormaliseToTheChineseDefaultTrack() {
        AiChatRunMessage preDocChannel = new AiChatRunMessage(1L, 2L, 3L, 4L,
                "prompt", List.of(), null, List.of());
        assertEquals("zh-CN", preDocChannel.locale());

        AiChatRunMessage preIdentityChannel = new AiChatRunMessage(1L, 2L, 3L, 4L,
                "prompt", List.of(), null, List.of(), List.of(), false);
        assertEquals("zh-CN", preIdentityChannel.locale());
    }

    @Test
    void englishTagsOfAnyShapeLandOnTheEnUsTrack() {
        assertEquals("en-US", withLocale("en").locale());
        assertEquals("en-US", withLocale("en-US").locale());
        assertEquals("en-US", withLocale("  en-GB  ").locale());
    }

    @Test
    void missingBlankAndUnsupportedTagsKeepTheChineseDefault() {
        assertEquals("zh-CN", withLocale(null).locale());
        assertEquals("zh-CN", withLocale("").locale());
        assertEquals("zh-CN", withLocale("   ").locale());
        assertEquals("zh-CN", withLocale("fr-FR").locale());
    }

    private static AiChatRunMessage withLocale(String locale) {
        return new AiChatRunMessage(1L, 2L, 3L, 4L, "prompt", List.of(), null,
                List.of(), List.of(), false, locale);
    }
}
