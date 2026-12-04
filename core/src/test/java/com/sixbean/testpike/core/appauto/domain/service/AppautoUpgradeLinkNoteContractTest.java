package com.sixbean.testpike.core.appauto.domain.service;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppautoUpgradeLinkNoteContractTest {

    private static final String BUNDLE = "locales.appauto-upgrade-link";

    @Test
    @DisplayName("the suspected-upgrade note keeps the wording the panel has always shown")
    void noteKeepsPanelWording() {
        String note = LocaleBundleText.text(BUNDLE, "link.suspectedUpgrade",
                "node-a", "2.4.0", 24, "92.5", "61.0", 31L);
        assertTrue(note.startsWith("疑似升级引入"), note); // no-cjk-keep: the stored zh sentence is the wording under test
        assertTrue(note.contains("node-a"), note);
        assertTrue(note.contains("2.4.0"), note);
        assertFalse(note.contains("{0}"), note);
        assertFalse(note.contains("{5}"), note);
    }

    @Test
    @DisplayName("every positional value lands in the sentence")
    void positionalValuesLandInSentence() {
        String note = LocaleBundleText.text(BUNDLE, "link.suspectedUpgrade",
                "node-b", "1.9.2", 48, "88.0", "70.5", 18L);
        assertTrue(note.contains("node-b"), note);
        assertTrue(note.contains("1.9.2"), note);
        assertTrue(note.contains("48"), note);
        assertTrue(note.contains("88.0"), note);
        assertTrue(note.contains("70.5"), note);
        assertTrue(note.contains("18"), note);
    }
}
