package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.List;

/**
 * Output contract of the seven vision faces. Each face pins the shape its
 * consumer can rely on, because the faces answer three different kinds of
 * question: observation faces answer named sections, the locate fallback
 * answers one click point, and popup learning answers one reusable rule.
 *
 * <p>The contract is deliberately narrow. For section faces it pins the
 * section keys (named sections, verbatim annotation lines). For the point
 * face it pins screenshot pixel coordinates — pixels, not normalized ratios,
 * because that is what the executor clicks. For the rule face it pins only
 * the top-level keys; the inner rule structure is validated downstream by the
 * single rule gate in core, and duplicating that here would create a second
 * source of truth.
 *
 * <p>Version goes into the {@code schema} field of the answer, so a stored
 * output always says which contract it was produced under. Section faces
 * require the stamp. Point and rule faces tolerate an answer written before
 * the stamp existed: their consumers refuse a bad payload rather than inject
 * it, so a valid payload must keep working across the rollout. A foreign
 * stamp, however, is always a defect.
 */
public final class VisionOutputSchema {

    /** Contract version stamped into every answer. */
    public static final int SCHEMA_VERSION = 1;

    /** Point answers carry these numeric fields (screenshot pixel coordinates). */
    public static final List<String> POINT_FIELDS = List.of("x", "y");

    private VisionOutputSchema() {
    }

    /** Shape of the answer a face produces; each shape has its own validator. */
    public enum Shape {
        /** Named sections rendered back into text. */
        SECTIONS,
        /** One click point in screenshot pixel coordinates. */
        POINT,
        /** One reusable rule object with its one-line title. */
        RULE
    }

    /**
     * The seven faces that read a picture through a vision model. The token is
     * the stable part of the schema id and the key that ties a stored answer
     * to the face that produced it.
     */
    public enum Feature {
        PROTOTYPE_SUMMARY("prototype-summary", Shape.SECTIONS,
                List.of("page", "navigation", "fields", "actions", "validation", "annotations"),
                List.of()),
        VERBATIM_TRANSCRIPT("verbatim-transcript", Shape.SECTIONS, List.of("body"), List.of()),
        FAILURE_SCREENSHOT("failure-screenshot", Shape.SECTIONS,
                List.of("scene", "observations", "evidence", "uncertainties"), List.of()),
        USER_IMAGE("user-image", Shape.SECTIONS,
                List.of("content", "text", "uncertainties"), List.of()),
        VISUAL_LOCATE("visual-locate", Shape.POINT, List.of(), List.of()),
        POPUP_LEARN("popup-learn", Shape.RULE, List.of(), List.of("rule", "title")),
        FAILURE_ATTRIBUTION("failure-attribution", Shape.SECTIONS,
                List.of("evidence", "attribution", "uncertainties"), List.of());

        private final String token;
        private final Shape shape;
        private final List<String> requiredSections;
        private final List<String> requiredKeys;

        Feature(String token, Shape shape, List<String> requiredSections, List<String> requiredKeys) {
            this.token = token;
            this.shape = shape;
            this.requiredSections = requiredSections;
            this.requiredKeys = requiredKeys;
        }

        public String token() {
            return token;
        }
    }

    /** Schema id stamped into the answer of a face, e.g. {@code vision.prototype-summary/v1}. */
    public static String schemaId(Feature feature) {
        return schemaPrefix(feature) + SCHEMA_VERSION;
    }

    /**
     * Version-tolerant prefix of the schema id. Validation accepts any answer
     * of the same face, so a later contract bump stays readable instead of
     * turning every stored output into a parse failure.
     */
    public static String schemaPrefix(Feature feature) {
        return "vision." + feature.token() + "/v";
    }

    /** Shape of the answer this face produces. */
    public static Shape shapeOf(Feature feature) {
        return feature.shape;
    }

    /** Ordered section keys a section-shaped answer must carry. */
    public static List<String> requiredSections(Feature feature) {
        return feature.requiredSections;
    }

    /** Top-level keys a rule-shaped answer must carry. */
    public static List<String> requiredKeys(Feature feature) {
        return feature.requiredKeys;
    }

    /** Locate answers carry coordinates, not sections. */
    public static boolean isLocate(Feature feature) {
        return feature.shape == Shape.POINT;
    }
}
