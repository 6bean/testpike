package com.sixbean.testpike.aiservice.doc.domain.component;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * Outcome of one parse round of a vision answer: either a validated node or
 * the named defects that stopped it. Kept as its own file so the parser class
 * stays a single-purpose component.
 *
 * @param node    validated root (null when the round failed)
 * @param defects named reasons of the failure (empty when the round passed)
 */
record VisionParseAttempt(JsonNode node, List<String> defects) {

    static VisionParseAttempt valid(JsonNode node) {
        return new VisionParseAttempt(node, List.of());
    }

    static VisionParseAttempt invalid(List<String> defects) {
        return new VisionParseAttempt(null, defects);
    }

    boolean valid() {
        return node != null;
    }
}
