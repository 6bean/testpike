package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structured output contract of the seven vision faces. The contract exists
 * so downstream injection and diff comparison read named sections instead of
 * hoping a free markdown card kept its shape. Two honesty rules are pinned
 * here: a repaired (fence-stripped) answer is still structured but says it was
 * repaired, and an answer that cannot be validated degrades to the verbatim
 * text with no invented structure.
 */
class VisionOutputParserTest {

    private static String summaryJson(String... sectionPairs) {
        StringBuilder sections = new StringBuilder();
        for (int i = 0; i < sectionPairs.length; i += 2) {
            if (sections.length() > 0) {
                sections.append(',');
            }
            sections.append("{\"key\":\"").append(sectionPairs[i])
                    .append("\",\"title\":\"").append(sectionPairs[i])
                    .append("\",\"lines\":[\"").append(sectionPairs[i + 1]).append("\"]}");
        }
        return "{\"schema\":\"vision.prototype-summary/v1\",\"sections\":["
                + sections + "]}";
    }

    private static String fullSummary() {
        return summaryJson("page", "标签页管理",
                "navigation", "系统设置 / 标签",
                "fields", "名称输入框",
                "actions", "新建标签",
                "validation", "名称必填",
                "annotations", "REQ-I01：标签名唯一");
    }

    @Test
    void strictJsonOfEveryRequiredSectionIsAccepted() {
        VisionParseResult result = VisionOutputParser.parse(fullSummary(), Feature.PROTOTYPE_SUMMARY);

        assertTrue(result.structured(), "a complete answer must stay structured: " + result.defects());
        assertEquals(VisionParseResult.FORMAT_JSON, result.format());
        assertNotNull(result.json());
        assertTrue(result.defects().isEmpty(), "no repair may be claimed for a clean answer");
        assertEquals(List.of("page", "navigation", "fields", "actions", "validation", "annotations"),
                VisionOutputSchema.requiredSections(Feature.PROTOTYPE_SUMMARY));
    }

    @Test
    void fencedJsonIsAcceptedOnTheSingleRetryAndRecordsTheRepair() {
        String fenced = "```json\n" + fullSummary() + "\n```";

        VisionParseResult result = VisionOutputParser.parse(fenced, Feature.PROTOTYPE_SUMMARY);

        assertTrue(result.structured(), "the fenced form is the same fact and must not be dropped");
        assertEquals(List.of(VisionOutputParser.DEFECT_FENCE_STRIPPED), result.defects());
    }

    @Test
    void proseBeforeTheFenceIsStillRepairedNotInvented() {
        String chatty = "好的，以下是摘要卡：\n```json\n" + fullSummary() + "\n```\n如需补充请说明。";

        VisionParseResult result = VisionOutputParser.parse(chatty, Feature.PROTOTYPE_SUMMARY);

        assertTrue(result.structured(), "the fenced body is the answer: " + result.defects());
        assertEquals(List.of(VisionOutputParser.DEFECT_FENCE_STRIPPED), result.defects());
    }

    @Test
    void freeMarkdownDegradesToVerbatimTextWithNoInventedStructure() {
        String markdown = "## 页面名\n标签页管理\n## 需求标注\nREQ-I01：标签名唯一";

        VisionParseResult result = VisionOutputParser.parse(markdown, Feature.PROTOTYPE_SUMMARY);

        assertFalse(result.structured(), "a non-JSON card must never be reported as structured");
        assertEquals(VisionParseResult.FORMAT_TEXT_FALLBACK, result.format());
        assertNull(result.json(), "no structure may be fabricated on the fallback path");
        assertEquals(markdown, result.text(), "the original text must survive verbatim");
        assertTrue(result.defects().contains(VisionOutputParser.DEFECT_NOT_JSON),
                "the fallback reason must name the parse failure: " + result.defects());
    }

    @Test
    void missingRequiredSectionIsRefusedAndNamesTheSection() {
        String withoutAnnotations = summaryJson("page", "标签页管理",
                "navigation", "系统设置 / 标签",
                "fields", "名称输入框",
                "actions", "新建标签",
                "validation", "名称必填");

        VisionParseResult result = VisionOutputParser.parse(withoutAnnotations, Feature.PROTOTYPE_SUMMARY);

        assertFalse(result.structured(), "an incomplete structure must not pass as structured");
        assertTrue(result.defects().stream().anyMatch(d -> d.contains("annotations")),
                "the defect must name the missing section: " + result.defects());
    }

    @Test
    void schemaOfAnotherFeatureIsRefused() {
        VisionParseResult result = VisionOutputParser.parse(fullSummary(), Feature.VISUAL_LOCATE);

        assertFalse(result.structured(), "a summary answer must not satisfy the locate contract");
        assertTrue(result.defects().stream().anyMatch(d -> d.contains("schema")),
                "the defect must name the schema mismatch: " + result.defects());
    }

    @Test
    void locateAnswerNeedsNumericPixelCoordinatesNotNormalizedRatios() {
        String pixels = "{\"schema\":\"vision.visual-locate/v1\",\"x\":1280,\"y\":720,"
                + "\"confidence\":0.8,\"label\":\"submit button\"}";
        String strings = "{\"schema\":\"vision.visual-locate/v1\",\"x\":\"top left\",\"y\":null,"
                + "\"confidence\":0.8,\"label\":\"submit button\"}";

        assertTrue(VisionOutputParser.parse(pixels, Feature.VISUAL_LOCATE).structured(),
                "the locate answer carries screenshot pixels, the unit the executor clicks");
        assertFalse(VisionOutputParser.parse(strings, Feature.VISUAL_LOCATE).structured(),
                "a non-numeric coordinate is not a usable locate answer");
    }

    @Test
    void emptyAnswerIsAnHonestEmptyNotAFallbackWithText() {
        VisionParseResult result = VisionOutputParser.parse("   ", Feature.PROTOTYPE_SUMMARY);

        assertFalse(result.structured());
        assertEquals("", result.text());
        assertEquals(List.of(VisionOutputParser.DEFECT_EMPTY_OUTPUT), result.defects());
    }

    @Test
    void everyFaceCarriesItsOwnSchemaIdAndRequiredSections() {
        for (Feature feature : Feature.values()) {
            assertTrue(VisionOutputSchema.schemaId(feature)
                            .startsWith("vision." + feature.token() + "/v"),
                    "schema id must carry the face token: " + feature);
            if (VisionOutputSchema.shapeOf(feature) == VisionOutputSchema.Shape.SECTIONS) {
                assertFalse(VisionOutputSchema.requiredSections(feature).isEmpty(),
                        "every section-shaped face must declare its required sections: " + feature);
            }
        }
    }
}
