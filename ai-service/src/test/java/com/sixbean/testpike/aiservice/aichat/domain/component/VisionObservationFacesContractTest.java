package com.sixbean.testpike.aiservice.aichat.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummaryRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Structured-output contract of the two observation faces (failure scene and
 * dialog user image): each default prompt names its schema id and required
 * sections, a structured answer renders section headings into the observation
 * block, and a free-text answer stays verbatim — the honest degradation path
 * that keeps older free-prose answers readable.
 */
class VisionObservationFacesContractTest {

    @Test
    void failureScenePromptDeclaresTheScreenshotContract() {
        assertPromptDeclares(FailureScenePromptTemplate.SYSTEM,
                VisionOutputSchema.Feature.FAILURE_SCREENSHOT);
    }

    @Test
    void userImagePromptDeclaresTheUserImageContract() {
        assertPromptDeclares(ChatUserImagePromptTemplate.SYSTEM,
                VisionOutputSchema.Feature.USER_IMAGE);
    }

    private static void assertPromptDeclares(String prompt, VisionOutputSchema.Feature feature) {
        assertTrue(prompt.contains(VisionOutputSchema.schemaId(feature)),
                "schema id missing: " + VisionOutputSchema.schemaId(feature));
        for (String key : VisionOutputSchema.requiredSections(feature)) {
            assertTrue(prompt.contains("\"" + key + "\""), "section key missing: " + key);
        }
    }

    @Test
    void structuredAnswerRendersSectionHeadingsForBothFaces() {
        String failureJson = """
                {"schema":"vision.failure-screenshot/v1","sections":[
                  {"key":"scene","title":"scene","lines":["order list page shows a timeout banner"]},
                  {"key":"observations","title":"observations","lines":["submit button greyed out"]},
                  {"key":"evidence","title":"evidence","lines":["banner text: service timeout"]},
                  {"key":"uncertainties","title":"uncertainties","lines":["timeout source unknown"]}]}
                """;
        String rendered = VisionSummaryRenderer.render(
                VisionOutputParser.parse(failureJson, VisionOutputSchema.Feature.FAILURE_SCREENSHOT),
                VisionOutputSchema.Feature.FAILURE_SCREENSHOT);
        assertTrue(rendered.contains("## scene"), rendered);
        assertTrue(rendered.contains("- submit button greyed out"), rendered);

        String userJson = """
                {"schema":"vision.user-image/v1","sections":[
                  {"key":"content","title":"content","lines":["settings page"]},
                  {"key":"text","title":"text","lines":["save"]},
                  {"key":"uncertainties","title":"uncertainties","lines":["button state unclear"]}]}
                """;
        String userRendered = VisionSummaryRenderer.render(
                VisionOutputParser.parse(userJson, VisionOutputSchema.Feature.USER_IMAGE),
                VisionOutputSchema.Feature.USER_IMAGE);
        assertTrue(userRendered.contains("## text"), userRendered);
    }

    @Test
    void freeTextAnswerStaysVerbatim() {
        String prose = "page stayed on the order list with a timeout banner, submit disabled";
        String rendered = VisionSummaryRenderer.render(
                VisionOutputParser.parse(prose, VisionOutputSchema.Feature.FAILURE_SCREENSHOT),
                VisionOutputSchema.Feature.FAILURE_SCREENSHOT);
        assertEquals(prose, rendered);
    }
}
