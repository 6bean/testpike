package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Per-section quota of the prototype summary card. A single tail cut on the
 * whole card silently dropped every later section (the requirement
 * annotation lines live last and are frequently the only carrier of the
 * fact), so each section carries its own quota and announces its own cut,
 * and the annotation section gets the wider quota that the total cap must
 * never take away.
 */
class VisionSummarySectionCapperTest {

    private static String section(String heading, String body) {
        return heading + "\n" + body + "\n";
    }

    @Test
    void overQuotaSectionsAreCutInPlaceWithNamedMarkers() {
        String card = section("## 页面名", "标签页管理")
                + section("## 字段清单", "字".repeat(5000))
                + section("## 需求标注", "REQ-I01：" + "字".repeat(9000));

        VisionSummaryCapResult result = VisionSummarySectionCapper.cap(card, 12000, 2000, 6000);

        assertTrue(result.text().length() <= 12000,
                "the whole card must respect the total quota: " + result.text().length());
        assertTrue(result.text().contains("保留前 2000 字"),
                "the field-list section must announce its own cut: " + result.text().length());
        assertTrue(result.text().contains("保留前 6000 字"),
                "the annotation section must announce its own cut");
        assertEquals(List.of("字段清单", "需求标注"), result.truncatedSections(),
                "both cut sections must be named in the metadata");
        assertTrue(result.text().indexOf("## 需求标注") > result.text().indexOf("## 字段清单"),
                "section order must be preserved");
        assertTrue(result.text().contains("标签页管理"), "untouched sections stay verbatim");
    }

    @Test
    void annotationSectionSurvivesTheTotalCapWhileTrailingSectionsAreNamed() {
        String annotation = section("## 需求标注", "REQ-I02：" + "注".repeat(4000));
        String card = section("## 页面名", "标签页管理")
                + section("## 导航", "字".repeat(2500))
                + section("## 字段清单", "字".repeat(2500))
                + section("## 操作", "字".repeat(2500))
                + annotation;

        VisionSummaryCapResult result = VisionSummarySectionCapper.cap(card, 6000, 4000, 6000);

        assertTrue(result.text().length() <= 6000,
                "total quota still binds: " + result.text().length());
        assertTrue(result.text().contains("REQ-I02："),
                "the annotation carrier must never be dropped by the total cap");
        assertTrue(result.text().contains("注".repeat(100)),
                "annotation body must survive substantially intact");
        assertFalse(result.droppedSections().isEmpty(),
                "whatever falls out of the total cap must be named, not silently cut");
        for (String dropped : result.droppedSections()) {
            assertTrue(result.text().contains(dropped),
                    "the on-screen note must name the dropped section: " + dropped);
        }
    }

    @Test
    void cardWithinQuotaIsReturnedUntouched() {
        String card = section("## 页面名", "标签页管理") + section("## 需求标注", "REQ-I03：费率必填");

        VisionSummaryCapResult result = VisionSummarySectionCapper.cap(card, 12000, 2000, 6000);

        assertEquals(card, result.text());
        assertTrue(result.truncatedSections().isEmpty());
        assertTrue(result.droppedSections().isEmpty());
        assertFalse(result.truncated());
        assertNotEquals("", result.text());
    }

    @Test
    void headinglessBodyFallsBackToOneSectionAndKeepsTheVisibleCut() {
        String card = "字".repeat(300);

        VisionSummaryCapResult result = VisionSummarySectionCapper.cap(card, 50, 2000, 6000);

        assertTrue(result.text().length() <= 50, "a heading-less card still respects the total quota");
        assertTrue(result.text().contains("截断"), "the cut must stay visible: " + result.text());
        assertTrue(result.truncated());
    }

    @Test
    void circledNumberHeadingsAreRecognisedAsSections() {
        String card = "①页面名：标签页管理\n" + "②字段清单：" + "字".repeat(500) + "\n";

        VisionSummaryCapResult result = VisionSummarySectionCapper.cap(card, 12000, 100, 6000);

        assertEquals(List.of("字段清单"), result.truncatedSections(),
                "the circled-number heading shape of the summary rules must be split too");
        assertTrue(result.text().contains("标签页管理"));
    }
}
