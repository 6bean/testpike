package com.sixbean.testpike.core.spec.domain.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keyed accumulator shared by the three request-material parsers.
 * <p>Imported captures are noisy: the same logical endpoint shows up once per
 * recorded call (different concrete ids, query values, repeated headers). This
 * merges every occurrence onto the folded match key produced by
 * {@link ContractMatchKeyRules}, deduplicates parameters by name+location,
 * keeps the first non-blank content type and request title, so one capture
 * session yields one draft endpoint row per contract-shaped endpoint — the
 * same endpointKey space the OpenAPI inventory and the bidirectional tagging
 * joins already live in.
 */
public final class MaterialEndpointAccumulator {

    private final Map<String, MaterialEndpointDraft> byKey = new LinkedHashMap<>();

    /** Folds (method, rawPath) to the match key and returns the draft row. */
    public String touch(ContractMatchKeyRules rules, String method, String rawPath) {
        String key = rules.matchKey(method, rawPath);
        MaterialEndpointDraft draft = byKey.get(key);
        if (draft == null) {
            draft = new MaterialEndpointDraft();
            draft.method = method.toUpperCase(java.util.Locale.ROOT);
            draft.path = key.substring(key.indexOf(' ') + 1);
            byKey.put(key, draft);
        }
        return key;
    }

    public void addParameter(String key, ApiParameter parameter) {
        MaterialEndpointDraft draft = byKey.get(key);
        if (draft != null) {
            draft.parameters.putIfAbsent(parameter.name() + ":" + parameter.location(), parameter);
        }
    }

    public void setContentType(String key, String contentType) {
        MaterialEndpointDraft draft = byKey.get(key);
        if (draft != null && contentType != null && !contentType.isBlank()
                && draft.requestContentType == null) {
            draft.requestContentType = contentType.split(";", 2)[0].trim();
        }
    }

    public void setTitle(String key, String title) {
        MaterialEndpointDraft draft = byKey.get(key);
        if (draft != null && title != null && !title.isBlank() && draft.title == null) {
            draft.title = title;
        }
    }

    /** Sorted, deduplicated endpoint rows; structureHash from the single existing source. */
    public List<ApiEndpoint> build() {
        List<ApiEndpoint> out = new ArrayList<>();
        for (Map.Entry<String, MaterialEndpointDraft> entry : byKey.entrySet()) {
            MaterialEndpointDraft draft = entry.getValue();
            ApiEndpoint base = new ApiEndpoint(draft.method, draft.path, entry.getKey(),
                    null, draft.title, null, List.of(),
                    List.copyOf(draft.parameters.values()),
                    draft.requestContentType, null, Map.of(), Map.of(),
                    List.of(), false, null);
            out.add(new ApiEndpoint(base.method(), base.path(), base.endpointKey(),
                    base.operationId(), base.title(), base.description(), base.tags(),
                    base.parameters(), base.requestContentType(), base.requestSchema(),
                    base.responseSchemas(), base.responseSchemaTrees(), base.securityRefs(),
                    base.deprecated(), OpenApiSpecParser.structureHash(base)));
        }
        out.sort(Comparator.comparing(ApiEndpoint::endpointKey));
        return out;
    }

    /** Key lookup for parameter/content-type writes that happen after touch(). */
    public boolean hasKey(String key) {
        return byKey.containsKey(key);
    }

    /** Number of distinct folded endpoints collected so far. */
    public int size() {
        return byKey.size();
    }
}
