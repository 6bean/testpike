package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionParseResult;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummaryRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two document legs ship a default prompt each. A prompt that asks for
 * free markdown while the pipe expects the structured contract would push
 * every real answer onto the text-fallback path, so the defaults must name
 * the same contract the parser validates: schema id, required section keys,
 * and a shape that round-trips through parser and renderer.
 */
class VisionPromptContractTest {

    @Test
    void verbatimPromptAsksForItsSchemaAndBodySection() {
        String rules = DocumentImageTranscriberImpl.TRANSCRIBE_RULES;

        assertTrue(rules.contains(VisionOutputSchema.schemaId(VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT)),
                "the transcription prompt must name its schema id: " + rules);
        assertTrue(rules.contains("\"body\""),
                "the transcription prompt must ask for the body section: " + rules);

        String answer = "{\"schema\":\"" + VisionOutputSchema.schemaId(
                VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT) + "\",\"sections\":["
                + "{\"key\":\"body\",\"title\":\"Page one\",\"lines\":[\"# Title\",\"| a | b |\"]}]}";
        VisionParseResult parsed = VisionOutputParser.parse(answer,
                VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT);

        assertTrue(parsed.structured(), "an answer shaped as the prompt asks must parse: " + parsed.defects());
        String rendered = VisionSummaryRenderer.render(parsed,
                VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT);
        assertTrue(rendered.contains("| a | b |"), "verbatim lines must survive rendering: " + rendered);
    }

    @Test
    void summaryPromptNamesEveryRequiredSection() {
        String rules = DocumentImageTranscriberImpl.PROTOTYPE_SUMMARY_RULES;

        assertTrue(rules.contains(VisionOutputSchema.schemaId(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY)),
                "the summary prompt must name its schema id: " + rules);
        for (String key : VisionOutputSchema.requiredSections(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY)) {
            assertTrue(rules.contains("\"" + key + "\""),
                    "the summary prompt must ask for section key " + key + ": " + rules);
        }

        StringBuilder sections = new StringBuilder();
        for (String key : VisionOutputSchema.requiredSections(VisionOutputSchema.Feature.PROTOTYPE_SUMMARY)) {
            if (sections.length() > 0) {
                sections.append(',');
            }
            sections.append("{\"key\":\"").append(key).append("\",\"title\":\"")
                    .append(key).append("\",\"lines\":[\"sample\"]}");
        }
        String answer = "{\"schema\":\"" + VisionOutputSchema.schemaId(
                VisionOutputSchema.Feature.PROTOTYPE_SUMMARY) + "\",\"sections\":[" + sections + "]}";
        VisionParseResult parsed = VisionOutputParser.parse(answer,
                VisionOutputSchema.Feature.PROTOTYPE_SUMMARY);

        assertTrue(parsed.structured(), "an answer shaped as the prompt asks must parse: " + parsed.defects());
    }
}
