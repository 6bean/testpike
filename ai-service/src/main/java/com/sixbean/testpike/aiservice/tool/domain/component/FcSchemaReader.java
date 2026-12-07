package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Canonical input_schema → OpenAI {@code parameters} object reader (single
 * source shared by the FC assembly list and the deferred-catalog expansion —
 * one schema-shape verdict, no second copy). Unparseable or non-object JSON
 * fails closed to {@code null}: the caller drops that tool rather than
 * shipping a sick definition (provider 400 would break the whole request).
 *
 * <p>Registered argument examples ({@code exec_spec->'examples'}) are folded
 * into the same object here, so every materialization path carries them from
 * one place. Examples are advisory: a malformed registration is skipped with a
 * warning and the tool keeps its plain schema — never dropped. A schema that
 * already spells its own {@code examples} keyword owns that slot; the
 * registration never overwrites the tool's own contract.
 */
final class FcSchemaReader {

    private static final Logger log = LoggerFactory.getLogger(FcSchemaReader.class);

    private FcSchemaReader() {
    }

    /** Parse the item's schema; {@code null} = fail-closed drop (warn observable). */
    static JsonNode read(ObjectMapper mapper, ToolFcAssemblyRemoteItem item) {
        try {
            JsonNode node = mapper.readTree(item.inputSchemaJson());
            if (!node.isObject()) {
                log.warn("FC assembly dropped tool {} (toolId={}): input_schema is not a JSON object",
                        item.name(), item.toolId());
                return null;
            }
            return withExamples(mapper, (ObjectNode) node, item);
        } catch (Exception e) {
            log.warn("FC assembly dropped tool {} (toolId={}): input_schema failed to parse {}",
                    item.name(), item.toolId(), e.getMessage());
            return null;
        }
    }

    /** Fold the registered examples in unless the schema already declares its own. */
    private static JsonNode withExamples(ObjectMapper mapper, ObjectNode schema,
                                        ToolFcAssemblyRemoteItem item) {
        String examplesJson = item.examplesJson();
        if (examplesJson == null || examplesJson.isBlank() || schema.has("examples")) {
            return schema;
        }
        try {
            JsonNode examples = mapper.readTree(examplesJson);
            if (!examples.isArray() || examples.isEmpty()) {
                log.warn("FC assembly keeps tool {} (toolId={}) without examples:"
                        + " the registration is not a non-empty array", item.name(), item.toolId());
                return schema;
            }
            for (JsonNode example : examples) {
                if (!example.isObject()) {
                    log.warn("FC assembly keeps tool {} (toolId={}) without examples:"
                            + " an entry is not a JSON object", item.name(), item.toolId());
                    return schema;
                }
            }
            schema.set("examples", examples);
            return schema;
        } catch (Exception e) {
            log.warn("FC assembly keeps tool {} (toolId={}) without examples:"
                    + " the registration does not parse ({})", item.name(), item.toolId(),
                    e.getMessage());
            return schema;
        }
    }
}
