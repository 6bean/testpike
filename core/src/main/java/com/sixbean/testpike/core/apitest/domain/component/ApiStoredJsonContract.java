package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Stored-JSON column shape gate (apitest domain, single source).
 * <p>Request-level (tp_apitest_request) and collection-level (tp_apitest_collection
 * headers_json/auth_json) save chains share one normalizer: blank/null input
 * lands on the column default, non-JSON fails closed naming the offending text,
 * and the array-vs-object shape is enforced per field. Refusals delegate to
 * {@link ApiStoredJsonRefusals} so every judge site carries one dictionary key
 * and one bilingual sentence; the business verdict stays VALIDATION_ERROR.
 */
public final class ApiStoredJsonContract {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ApiStoredJsonContract() {
        // static gate, no instances
    }

    /**
     * Normalize a stored-JSON column value: null/blank → fallback, parse or fail,
     * shape check (wantArray: []-style row array; otherwise {}-style object).
     */
    public static String normalize(String raw, String fallback, String field, boolean wantArray) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(raw);
        } catch (Exception e) {
            throw ApiStoredJsonRefusals.notJson(field, raw);
        }
        if (wantArray && !node.isArray()) {
            throw ApiStoredJsonRefusals.arrayRequired(field);
        }
        if (!wantArray && !node.isObject()) {
            throw ApiStoredJsonRefusals.objectRequired(field);
        }
        return node.toString();
    }

    /** Re-parse an already-normalized document for the contract gates (shape guaranteed valid). */
    public static JsonNode read(String json, String field) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw ApiStoredJsonRefusals.unreadable(field);
        }
    }
}
