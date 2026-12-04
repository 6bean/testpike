package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Single renderer of parsed vision answers into the text downstream stores
 * and injects. The structure is the source of truth; this class is the only
 * place that turns it back into text, so a stored summary and an injected
 * summary can never drift into two shapes.
 *
 * <p>Rendering keeps information additive against the legacy free markdown:
 * every section arrives as a heading line carrying the section title the
 * model wrote, and every line stays verbatim (annotation lines in particular
 * are never paraphrased). A verbatim transcript keeps its raw line breaks —
 * wrapping it into bullets would corrupt tables and spacing. An answer that
 * did not parse hands back exactly the text the model wrote.
 */
public final class VisionSummaryRenderer {

    private VisionSummaryRenderer() {
    }

    /** Renders one parsed answer; never invents content for a fallback. */
    public static String render(VisionParseResult parsed, Feature feature) {
        if (parsed == null) {
            return "";
        }
        if (!parsed.structured() || parsed.json() == null) {
            return parsed.text() == null ? "" : parsed.text();
        }
        if (VisionOutputSchema.shapeOf(feature) != VisionOutputSchema.Shape.SECTIONS) {
            // Point and rule answers carry no sections. Handing back the raw
            // answer keeps them from collapsing into an empty summary.
            return parsed.text() == null ? "" : parsed.text();
        }
        JsonNode sections = parsed.json().path("sections");
        if (feature == Feature.VERBATIM_TRANSCRIPT) {
            return renderVerbatim(sections);
        }
        StringBuilder out = new StringBuilder();
        for (JsonNode section : sections) {
            String title = section.path("title").asText("").strip();
            if (title.isEmpty()) {
                title = section.path("key").asText("").strip();
            }
            if (out.length() > 0) {
                out.append("\n\n");
            }
            out.append("## ").append(title);
            for (JsonNode line : section.path("lines")) {
                out.append("\n- ").append(line.asText(""));
            }
        }
        return out.toString();
    }

    private static String renderVerbatim(JsonNode sections) {
        StringBuilder out = new StringBuilder();
        for (JsonNode section : sections) {
            for (JsonNode line : section.path("lines")) {
                if (out.length() > 0) {
                    out.append('\n');
                }
                out.append(line.asText(""));
            }
        }
        return out.toString();
    }
}
