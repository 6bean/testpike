package com.sixbean.testpike.core.help.domain.service.impl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Locks the language-tag contract used by every help read, completion and
 * persist door: a request carrying a region or script sub-tag must fold onto
 * its primary tag, because the corpus stores one row per primary tag. Without
 * folding, an "en-US" write lands on a private track that "en" readers never
 * see and the bilingual pair ledger silently loses those chapters.
 */
class HelpLangTagFoldingTest {

    @Test
    void regionSubtagFoldsOntoPrimaryTag() {
        assertEquals("en", HelpServiceImpl.normalizeLang("en-US"));
        assertEquals("en", HelpServiceImpl.normalizeLang("EN-us"));
        assertEquals("zh", HelpServiceImpl.normalizeLang("zh-CN"));
        assertEquals("zh", HelpServiceImpl.normalizeLang("ZH-Hans"));
    }

    @Test
    void danglingSeparatorFoldsOntoLeadingTag() {
        assertEquals("en", HelpServiceImpl.normalizeLang("en-"));
    }

    @Test
    void blankRequestKeepsChineseCorpus() {
        assertEquals("zh", HelpServiceImpl.normalizeLang(null));
        assertEquals("zh", HelpServiceImpl.normalizeLang(""));
        assertEquals("zh", HelpServiceImpl.normalizeLang("  "));
    }

    @Test
    void plainTagAndUnknownTagPassThrough() {
        assertEquals("en", HelpServiceImpl.normalizeLang(" en "));
        assertEquals("fr", HelpServiceImpl.normalizeLang("fr"));
        assertEquals("-en", HelpServiceImpl.normalizeLang("-en"));
    }
}
