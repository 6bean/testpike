package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Descriptive examples registered in {@code exec_spec->'examples'} must reach the
 * request parameters through the shared reader — and never at the cost of the
 * tool itself: a malformed registration is skipped, a schema that spells its own
 * {@code examples} keeps its own text, and no registration leaves the schema
 * byte-equal to what the tool declared.
 */
class FcSchemaReaderExamplesTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SCHEMA =
            "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\"}}}";

    private static ToolFcAssemblyRemoteItem item(String schema, String examplesJson) {
        return new ToolFcAssemblyRemoteItem(7L, "demo.tool", 2, 1, schema, 5000, false,
                null, "demo", null, "1:1", examplesJson);
    }

    @Test
    void registeredExamplesRideIntoTheParametersObject() throws Exception {
        String examples = "[{\"keyword\":\"tags\",\"onlyReachable\":true}]";

        JsonNode read = FcSchemaReader.read(MAPPER, item(SCHEMA, examples));

        assertNotNull(read, "a registrable schema must never be dropped for its examples");
        assertTrue(read.path("examples").isArray());
        assertEquals("tags", read.path("examples").get(0).path("keyword").asText());
        assertEquals("string", read.path("properties").path("keyword").path("type").asText(),
                "the declared properties stay untouched");
    }

    @Test
    void schemaOwnExamplesWinOverTheRegistration() throws Exception {
        String schema = "{\"type\":\"object\",\"examples\":[{\"keyword\":\"own\"}]}";
        String examples = "[{\"keyword\":\"registered\"}]";

        JsonNode read = FcSchemaReader.read(MAPPER, item(schema, examples));

        assertNotNull(read);
        assertEquals("own", read.path("examples").get(0).path("keyword").asText(),
                "the tool's own contract keeps its slot");
    }

    @Test
    void malformedRegistrationIsSkippedWithoutDroppingTheTool() throws Exception {
        for (String broken : new String[] {
                "{\"keyword\":\"not-an-array\"}", "[]", "[1,2]", "[{\"a\":1}, \"tail\"]",
                "not-json"}) {
            JsonNode read = FcSchemaReader.read(MAPPER, item(SCHEMA, broken));

            assertNotNull(read, "examples are advisory: '" + broken + "' must not drop the tool");
            assertFalse(read.has("examples"), "no half-parsed examples for '" + broken + "'");
            assertEquals("object", read.path("type").asText());
        }
    }

    @Test
    void absentRegistrationLeavesTheSchemaUnchanged() throws Exception {
        JsonNode plain = FcSchemaReader.read(MAPPER, item(SCHEMA, null));
        JsonNode withBlank = FcSchemaReader.read(MAPPER, item(SCHEMA, "   "));

        assertNotNull(plain);
        assertFalse(plain.has("examples"));
        assertEquals(plain, withBlank, "a blank registration is the same as none");
        assertEquals(MAPPER.readTree(SCHEMA), plain, "pre-existing contract stays byte-equal");
    }
}
