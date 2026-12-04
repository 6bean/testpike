package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Text rendering of parsed vision answers. The structure is the source of
 * truth; the renderer must carry every section and every verbatim line into
 * the stored text, and a degraded answer must pass through untouched instead
 * of gaining an invented shape.
 */
class VisionSummaryRendererTest {

    private static final String SUMMARY_JSON =
            "{\"schema\":\"vision.prototype-summary/v1\",\"sections\":["
                    + "{\"key\":\"page\",\"title\":\"Page\",\"lines\":[\"Tab management\"]},"
                    + "{\"key\":\"navigation\",\"title\":\"Navigation\",\"lines\":[\"Settings / Tabs\"]},"
                    + "{\"key\":\"fields\",\"title\":\"Fields\",\"lines\":[\"Name\"]},"
                    + "{\"key\":\"actions\",\"title\":\"Actions\",\"lines\":[\"Create tab\"]},"
                    + "{\"key\":\"validation\",\"title\":\"Validation\",\"lines\":[\"Name required\"]},"
                    + "{\"key\":\"annotations\",\"title\":\"Requirement notes\","
                    + "\"lines\":[\"REQ-I01: tab name is unique\"]}]}";

    @Test
    void structuredSummaryRendersSectionsWithHeadingsAndVerbatimLines() {
        VisionParseResult parsed = VisionOutputParser.parse(SUMMARY_JSON, Feature.PROTOTYPE_SUMMARY);

        String text = VisionSummaryRenderer.render(parsed, Feature.PROTOTYPE_SUMMARY);

        assertTrue(text.contains("## Page"), "section title must survive as a heading: " + text);
        assertTrue(text.contains("Tab management"), "section line must survive: " + text);
        assertTrue(text.contains("REQ-I01: tab name is unique"),
                "annotation line must stay verbatim: " + text);
    }

    @Test
    void verbatimTranscriptKeepsRawLineBreaks() {
        String json = "{\"schema\":\"vision.verbatim-transcript/v1\",\"sections\":["
                + "{\"key\":\"body\",\"title\":\"Body\",\"lines\":[\"| a | b |\",\"| - | - |\"]}]}";
        VisionParseResult parsed = VisionOutputParser.parse(json, Feature.VERBATIM_TRANSCRIPT);

        String text = VisionSummaryRenderer.render(parsed, Feature.VERBATIM_TRANSCRIPT);

        assertEquals("| a | b |\n| - | - |", text,
                "a transcript must keep its own line structure, not gain bullets");
    }

    @Test
    void degradedAnswerPassesThroughUntouched() {
        String freeform = "## Page\nTab management";
        VisionParseResult parsed = VisionOutputParser.parse(freeform, Feature.PROTOTYPE_SUMMARY);

        assertFalse(parsed.structured());

        assertEquals(freeform, VisionSummaryRenderer.render(parsed, Feature.PROTOTYPE_SUMMARY),
                "an unparsed answer must not be reshaped");
    }
}
