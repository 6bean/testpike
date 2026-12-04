package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import com.sixbean.testpike.aiservice.locate.domain.component.VisualLocatePromptTemplate;
import com.sixbean.testpike.aiservice.popuplearn.domain.component.PopupLearnPromptTemplate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the two functional faces that read a picture and return an
 * actionable object instead of prose: the locate fallback answers one click
 * point in screenshot pixel coordinates, and popup learning answers one
 * reusable rule. Both keep working on answers written before the schema id
 * existed — their consumers refuse instead of injecting, so a schema-missing
 * answer must still be usable when the payload itself is valid.
 */
class VisionFunctionalFacesContractTest {

    @Test
    void locatePromptDeclaresItsSchemaAndPixelContract() {
        String prompt = VisualLocatePromptTemplate.SYSTEM;
        assertTrue(prompt.contains(VisionOutputSchema.schemaId(Feature.VISUAL_LOCATE)),
                "schema id missing: " + VisionOutputSchema.schemaId(Feature.VISUAL_LOCATE));
        for (String field : VisionOutputSchema.POINT_FIELDS) {
            assertTrue(prompt.contains("\"" + field + "\""), "point field missing: " + field);
        }
        assertTrue(prompt.contains("\"label\""), "label field missing");
        assertTrue(prompt.contains("\"confidence\""), "confidence field missing");
        assertTrue(prompt.contains("像素"), "prompt must keep saying coordinates are pixels");
    }

    @Test
    void popupLearnPromptsDeclareTheirSchemaAndRuleContract() {
        for (String prompt : new String[]{PopupLearnPromptTemplate.SYSTEM,
                PopupLearnPromptTemplate.systemContractFor("en-US")}) {
            assertTrue(prompt.contains(VisionOutputSchema.schemaId(Feature.POPUP_LEARN)),
                    "schema id missing: " + VisionOutputSchema.schemaId(Feature.POPUP_LEARN));
            for (String key : VisionOutputSchema.requiredKeys(Feature.POPUP_LEARN)) {
                assertTrue(prompt.contains("\"" + key + "\""), "rule key missing: " + key);
            }
        }
    }

    @Test
    void locateAnswerKeepsPixelCoordinatesBecausePixelsAreNotNormalized() {
        String answer = "{\"x\":320,\"y\":540,\"label\":\"提交按钮\",\"confidence\":0.91}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.VISUAL_LOCATE);

        assertTrue(result.structured(), "pixel coordinates must be accepted: " + result.defects());
        assertEquals(320, result.json().path("x").intValue());
        assertEquals(540, result.json().path("y").intValue());
        assertEquals(0.91, result.json().path("confidence").doubleValue(), 1e-9);
    }

    @Test
    void locateAnswerWithSchemaAndPixelCoordinatesIsAccepted() {
        String answer = "{\"schema\":\"vision.visual-locate/v1\",\"x\":1280,\"y\":720,"
                + "\"label\":\"submit\",\"confidence\":0.8}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.VISUAL_LOCATE);

        assertTrue(result.structured(), String.valueOf(result.defects()));
        assertEquals(1280, result.json().path("x").intValue());
    }

    @Test
    void locateAnswerWithoutNumericCoordinatesFallsBackInsteadOfGuessing() {
        String answer = "{\"x\":\"左上角\",\"y\":null,\"label\":\"按钮\",\"confidence\":0.8}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.VISUAL_LOCATE);

        assertFalse(result.structured(), "a guess is worse than an honest refusal");
        assertFalse(result.defects().isEmpty());
    }

    @Test
    void popupRuleAnswerStaysUsableWithoutSchemaId() {
        String answer = "{\"rule\":{\"detect\":{\"textContains\":\"用户隐私政策\"},"
                + "\"dismiss\":{\"action\":\"app.tap\",\"target\":{\"text\":\"同意\"}}},"
                + "\"title\":\"隐私弹窗-同意按钮\"}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.POPUP_LEARN);

        assertTrue(result.structured(), "a valid rule must not be dropped: " + result.defects());
        assertEquals("隐私弹窗-同意按钮", result.json().path("title").asText());
        assertTrue(result.json().path("rule").isObject());
    }

    @Test
    void popupRuleAnswerWithoutTitleFallsBack() {
        String answer = "{\"rule\":{\"detect\":{}}}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.POPUP_LEARN);

        assertFalse(result.structured());
        assertTrue(result.defects().stream().anyMatch(d -> d.contains("title")),
                String.valueOf(result.defects()));
    }

    @Test
    void popupRuleAnswerWithForeignSchemaIdIsRefused() {
        String answer = "{\"schema\":\"vision.user-image/v1\",\"rule\":{\"detect\":{}},"
                + "\"title\":\"popup\"}";

        VisionParseResult result = VisionOutputParser.parse(answer, Feature.POPUP_LEARN);

        assertFalse(result.structured(), "a foreign contract id means the answer belongs elsewhere");
        assertTrue(result.defects().stream().anyMatch(d -> d.contains("schema-mismatch")),
                String.valueOf(result.defects()));
    }
}
