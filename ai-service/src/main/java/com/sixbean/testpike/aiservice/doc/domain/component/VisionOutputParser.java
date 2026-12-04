package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Shape;
import com.sixbean.testpike.common.util.JsonOutputExtractor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Parser of the structured vision answers. Three paths, in this order:
 *
 * <ol>
 *   <li>the answer is already strict JSON and satisfies the face contract;</li>
 *   <li>one retry after extracting the fenced JSON body — a chatty preface or
 *       a code fence is the same fact, not a different one, so the answer is
 *       kept and the repair is recorded;</li>
 *   <li>the verbatim text is kept with {@code format=text-fallback} and named
 *       defects. No structure is invented: downstream code sees an honest
 *       text answer and can still inject or compare it.</li>
 * </ol>
 *
 * Validation follows the face shape: section faces must carry their named
 * sections and the schema stamp; the locate face must carry numeric pixel
 * coordinates; the rule face must carry its top-level keys. Point and rule
 * answers written before the stamp existed stay usable — their consumers
 * refuse a bad payload instead of injecting it, so the payload itself is the
 * gate there — while a foreign stamp always marks the answer as a defect.
 *
 * JSON extraction goes through the shared {@link JsonOutputExtractor} so the
 * repo keeps a single fence/prefix stripper.
 */
public final class VisionOutputParser {

    /** The answer did not parse as a JSON object at all. */
    public static final String DEFECT_NOT_JSON = "not-json";

    /** The answer needed the single fence/prefix repair round. */
    public static final String DEFECT_FENCE_STRIPPED = "fence-stripped";

    /** The model returned nothing to parse. */
    public static final String DEFECT_EMPTY_OUTPUT = "empty-output";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private VisionOutputParser() {
    }

    /**
     * Parses one answer of a face. The input text is never mutated: the
     * fallback path hands back exactly what the model wrote.
     */
    public static VisionParseResult parse(String raw, Feature feature) {
        String trimmed = raw == null ? "" : raw.strip();
        if (trimmed.isEmpty()) {
            return new VisionParseResult(VisionParseResult.FORMAT_TEXT_FALLBACK, null, "",
                    List.of(DEFECT_EMPTY_OUTPUT));
        }

        VisionParseAttempt strict = attempt(trimmed, feature);
        if (strict.valid()) {
            return new VisionParseResult(VisionParseResult.FORMAT_JSON, strict.node(), trimmed, List.of());
        }

        String extracted = JsonOutputExtractor.extractJson(trimmed).strip();
        if (!extracted.isEmpty() && !extracted.equals(trimmed)) {
            VisionParseAttempt repaired = attempt(extracted, feature);
            if (repaired.valid()) {
                return new VisionParseResult(VisionParseResult.FORMAT_JSON, repaired.node(), trimmed,
                        List.of(DEFECT_FENCE_STRIPPED));
            }
            Set<String> merged = new LinkedHashSet<>(strict.defects());
            merged.addAll(repaired.defects());
            return fallback(trimmed, merged);
        }
        return fallback(trimmed, strict.defects());
    }

    private static VisionParseResult fallback(String text, java.util.Collection<String> defects) {
        List<String> named = defects.isEmpty() ? List.of(DEFECT_NOT_JSON) : List.copyOf(defects);
        return new VisionParseResult(VisionParseResult.FORMAT_TEXT_FALLBACK, null, text, named);
    }

    private static VisionParseAttempt attempt(String candidate, Feature feature) {
        JsonNode root;
        try {
            root = MAPPER.readTree(candidate);
        } catch (JsonProcessingException notJson) {
            return VisionParseAttempt.invalid(List.of(DEFECT_NOT_JSON));
        }
        if (root == null || !root.isObject()) {
            return VisionParseAttempt.invalid(List.of(DEFECT_NOT_JSON));
        }
        List<String> defects = new ArrayList<>();
        validateSchemaStamp(root, feature, defects);
        switch (VisionOutputSchema.shapeOf(feature)) {
            case SECTIONS -> validateSections(root, feature, defects);
            case POINT -> validatePoint(root, defects);
            case RULE -> validateRule(root, feature, defects);
        }
        return defects.isEmpty() ? VisionParseAttempt.valid(root) : VisionParseAttempt.invalid(defects);
    }

    private static void validateSchemaStamp(JsonNode root, Feature feature, List<String> defects) {
        String schema = root.path("schema").asText("");
        if (!schema.isBlank()) {
            if (!schema.startsWith(VisionOutputSchema.schemaPrefix(feature))) {
                defects.add("schema-mismatch:expected " + VisionOutputSchema.schemaId(feature)
                        + " got " + schema);
            }
            return;
        }
        if (VisionOutputSchema.shapeOf(feature) == Shape.SECTIONS) {
            defects.add("schema-missing:expected " + VisionOutputSchema.schemaId(feature));
        }
    }

    private static void validateSections(JsonNode root, Feature feature, List<String> defects) {
        JsonNode sections = root.path("sections");
        if (!sections.isArray() || sections.isEmpty()) {
            defects.add("missing-section:all (sections array absent or empty)");
            return;
        }
        Set<String> present = new LinkedHashSet<>();
        for (JsonNode section : sections) {
            if (!section.isObject()) {
                defects.add("bad-section-entry:expected object");
                continue;
            }
            String key = section.path("key").asText("").strip();
            if (key.isEmpty()) {
                defects.add("bad-section-entry:key missing");
                continue;
            }
            JsonNode lines = section.path("lines");
            if (!lines.isArray()) {
                defects.add("bad-section-entry:" + key + " lines must be an array");
            } else {
                for (JsonNode line : lines) {
                    if (!line.isTextual()) {
                        defects.add("bad-section-entry:" + key + " line is not text");
                        break;
                    }
                }
            }
            present.add(key);
        }
        for (String required : VisionOutputSchema.requiredSections(feature)) {
            if (!present.contains(required)) {
                defects.add("missing-section:" + required);
            }
        }
    }

    private static void validatePoint(JsonNode root, List<String> defects) {
        for (String field : VisionOutputSchema.POINT_FIELDS) {
            JsonNode value = root.path(field);
            if (!value.isNumber()) {
                defects.add("coordinate-not-numeric:" + field + "=" + value.asText());
            }
        }
        JsonNode confidence = root.path("confidence");
        if (!confidence.isMissingNode() && !confidence.isNull()) {
            if (!confidence.isNumber() || confidence.doubleValue() < 0 || confidence.doubleValue() > 1) {
                defects.add("confidence-out-of-range:confidence=" + confidence.asText());
            }
        }
    }

    private static void validateRule(JsonNode root, Feature feature, List<String> defects) {
        for (String key : VisionOutputSchema.requiredKeys(feature)) {
            JsonNode value = root.path(key);
            if (value.isMissingNode() || value.isNull()) {
                defects.add("missing-key:" + key);
                continue;
            }
            if ("rule".equals(key) && !value.isObject()) {
                defects.add("bad-rule:rule must be an object");
            }
            if ("title".equals(key) && (!value.isTextual() || value.asText().isBlank())) {
                defects.add("bad-rule:title must be non-empty text");
            }
        }
    }
}
