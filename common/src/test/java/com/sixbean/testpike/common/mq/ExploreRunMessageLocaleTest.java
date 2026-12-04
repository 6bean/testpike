package com.sixbean.testpike.common.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Explore-run message locale channel : the UI locale that
 * opened the survey/explore request must survive the MQ hop, because an
 * HTTP header physically cannot cross the broker and the consumer thread
 * would narrate the run tail and exploration prose in the wrong language
 * otherwise. Normalisation reuses the single entry rule (an "en" tag
 * selects the en-US track, anything missing, blank or unsupported keeps
 * the Chinese default), and the pre-locale wire shape normalises to that
 * default so old payloads deserialise unchanged.
 */
class ExploreRunMessageLocaleTest {

    @Test
    void legacyWireShapeNormalisesToTheChineseDefaultTrack() {
        assertEquals("zh-CN", new ExploreRunMessage(1L, 2L, 3L).locale());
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

    private static ExploreRunMessage withLocale(String locale) {
        return new ExploreRunMessage(1L, 2L, 3L, locale);
    }
}
