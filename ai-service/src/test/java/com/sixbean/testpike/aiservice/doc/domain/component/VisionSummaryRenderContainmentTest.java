package com.sixbean.testpike.aiservice.doc.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rendered summary must carry every piece of information the legacy free
 * markdown carried: replacing the free answer with a structure may add shape,
 * never lose a section title or a verbatim line. Rendered text also has to stay
 * splittable by the section capper, otherwise the per-section quota silently
 * stops working on structured answers. Faces that answer with a point or a rule
 * are not section faces at all — rendering them must hand back the answer
 * instead of an empty string.
 */
class VisionSummaryRenderContainmentTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String LEGACY_SUMMARY = "## Page\nTab management page with a tab bar\n\n"
            + "## Navigation\nSettings / Tabs\n\n"
            + "## Fields\nName, Code\n\n"
            + "## Actions\nCreate tab\n\n"
            + "## Validation\nName is required\n\n"
            + "## Requirement notes\nREQ-I01: tab name is unique";

    @Test
    void renderedSummaryCarriesEveryLegacyTitleAndLine() {
        String json = prototypeSummaryJson();

        VisionParseResult parsed = VisionOutputParser.parse(json, Feature.PROTOTYPE_SUMMARY);
        assertTrue(parsed.structured(), "fixture must parse as structure: " + parsed.defects());
        String rendered = VisionSummaryRenderer.render(parsed, Feature.PROTOTYPE_SUMMARY);

        for (String legacyLine : LEGACY_SUMMARY.split("\n")) {
            String line = legacyLine.strip();
            if (line.isEmpty()) {
                continue;
            }
            String payload = line.startsWith("## ") ? line.substring(3).strip() : line;
            assertTrue(rendered.contains(payload),
                    "legacy information lost on the structured path: " + payload);
        }
    }

    @Test
    void renderedSummaryStaysSplittableByTheSectionCapper() {
        String rendered = VisionSummaryRenderer.render(
                VisionOutputParser.parse(prototypeSummaryJson(), Feature.PROTOTYPE_SUMMARY),
                Feature.PROTOTYPE_SUMMARY);

        VisionSummaryCapResult capped = VisionSummarySectionCapper.cap(rendered, 12000, 2000, 6000);

        assertEquals(rendered, capped.text(),
                "a summary inside every quota must pass the capper untouched");
        assertTrue(capped.text().contains("REQ-I01: tab name is unique"));
    }

    @Test
    void everySectionFaceRendersItsRequiredSections() {
        for (Feature feature : Feature.values()) {
            if (VisionOutputSchema.shapeOf(feature) != VisionOutputSchema.Shape.SECTIONS) {
                continue;
            }
            String marker = "line of " + feature.name();
            String json = requiredSectionsJson(feature, marker);

            VisionParseResult parsed = VisionOutputParser.parse(json, feature);
            assertTrue(parsed.structured(), feature + " answer must parse: " + parsed.defects());

            String rendered = VisionSummaryRenderer.render(parsed, feature);
            for (String key : VisionOutputSchema.requiredSections(feature)) {
                assertTrue(rendered.contains(marker),
                        feature + " lost the line of section " + key + ": " + rendered);
            }
        }
    }

    @Test
    void nonSectionFacesRenderTheirAnswerInsteadOfAnEmptySummary() {
        String pointJson = "{\"schema\":\"vision.visual-locate/v1\",\"x\":320,\"y\":180,\"confidence\":0.8}";
        VisionParseResult point = VisionOutputParser.parse(pointJson, Feature.VISUAL_LOCATE);
        assertTrue(point.structured());
        assertEquals(pointJson,
                VisionSummaryRenderer.render(point, Feature.VISUAL_LOCATE),
                "a point answer must survive rendering, not turn into an empty summary");

        String ruleJson = "{\"schema\":\"vision.popup-learn/v1\",\"title\":\"Dismiss banner\","
                + "\"rule\":{\"trigger\":\"banner visible\",\"action\":\"click close\"}}";
        VisionParseResult rule = VisionOutputParser.parse(ruleJson, Feature.POPUP_LEARN);
        assertTrue(rule.structured());
        assertFalse(VisionSummaryRenderer.render(rule, Feature.POPUP_LEARN).isBlank(),
                "a rule answer must survive rendering, not turn into an empty summary");
    }

    /** Same six sections the legacy free markdown listed, now in contract shape. */
    private static String prototypeSummaryJson() {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schema", VisionOutputSchema.schemaId(Feature.PROTOTYPE_SUMMARY));
        ArrayNode sections = root.putArray("sections");
        addSection(sections, "page", "Page", "Tab management page with a tab bar");
        addSection(sections, "navigation", "Navigation", "Settings / Tabs");
        addSection(sections, "fields", "Fields", "Name, Code");
        addSection(sections, "actions", "Actions", "Create tab");
        addSection(sections, "validation", "Validation", "Name is required");
        addSection(sections, "annotations", "Requirement notes", "REQ-I01: tab name is unique");
        return root.toString();
    }

    private static String requiredSectionsJson(Feature feature, String marker) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("schema", VisionOutputSchema.schemaId(feature));
        ArrayNode sections = root.putArray("sections");
        for (String key : VisionOutputSchema.requiredSections(feature)) {
            addSection(sections, key, key, marker);
        }
        return root.toString();
    }

    private static void addSection(ArrayNode sections, String key, String title, String line) {
        ObjectNode section = sections.addObject();
        section.put("key", key);
        section.put("title", title);
        section.putArray("lines").add(line);
    }
}
