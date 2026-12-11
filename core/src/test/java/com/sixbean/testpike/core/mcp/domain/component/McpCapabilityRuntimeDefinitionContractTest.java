package com.sixbean.testpike.core.mcp.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.api.dto.McpToolRuntimeDefinitionView;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the runtime tool face: the definitions an external agent sees are rendered from the
 * tool rows, not from a list kept in the api module.
 *
 * <p>The assertions are derived from the rows the registry really holds, so the seed may grow
 * without turning this contract red, while a definition that fell back to the short registry title,
 * lost its parameter schema, or drifted to a second write class still does.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpCapabilityRuntimeDefinitionContractTest {

    @Autowired
    private McpCapabilityService service;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void everyActiveCapabilityRendersExactlyOneDefinition() {
        Map<String, McpCapabilityView> registry = service.listActive().stream()
                .collect(Collectors.toMap(McpCapabilityView::capabilityKey, Function.identity()));
        assertFalse(registry.isEmpty(), "the registry must hold at least one active capability");

        List<McpToolRuntimeDefinitionView> definitions = service.listRuntimeDefinitions();
        assertEquals(registry.keySet(),
                definitions.stream().map(McpToolRuntimeDefinitionView::capabilityKey)
                        .collect(Collectors.toSet()),
                "the wire face must cover exactly the active capabilities, no more and no fewer");
    }

    @Test
    void runtimeProseReplacesTheShortRegistryTitle() {
        Map<String, McpCapabilityView> registry = service.listActive().stream()
                .collect(Collectors.toMap(McpCapabilityView::capabilityKey, Function.identity()));

        for (McpToolRuntimeDefinitionView definition : service.listRuntimeDefinitions()) {
            String description = definition.description();
            assertNotNull(description, definition.capabilityKey() + " must carry a description");
            assertFalse(description.isBlank(), definition.capabilityKey() + " must carry a description");
            assertEquals(false, description.equals(registry.get(definition.capabilityKey()).titleZh()),
                    definition.capabilityKey()
                            + " still renders the short registry title as its wire description");
        }
    }

    @Test
    void declaredSchemasCarryTheirParameters() throws Exception {
        for (McpToolRuntimeDefinitionView definition : service.listRuntimeDefinitions()) {
            JsonNode schema = json.readTree(definition.inputSchemaJson());
            assertEquals("object", schema.path("type").asText(),
                    definition.capabilityKey() + " must declare an object root");
            assertTrue(schema.path("properties").isObject(),
                    definition.capabilityKey() + " must declare its parameter map");
            assertTrue(schema.path("required").isArray(),
                    definition.capabilityKey() + " must declare which parameters are required");
        }
    }

    @Test
    void writeFlagFollowsTheBoundEndpoint() {
        Map<String, McpCapabilityView> registry = service.listActive().stream()
                .collect(Collectors.toMap(McpCapabilityView::capabilityKey, Function.identity()));

        for (McpToolRuntimeDefinitionView definition : service.listRuntimeDefinitions()) {
            McpCapabilityView view = registry.get(definition.capabilityKey());
            assertEquals(view.writeFlag(), definition.writeTool(),
                    definition.capabilityKey() + " disagrees with the registry on the write class");
            assertEquals(view.scope(), definition.requiredScope(),
                    definition.capabilityKey() + " disagrees with the registry on the scope");
            assertEquals(view.confirmMode(), definition.confirmMode(),
                    definition.capabilityKey() + " disagrees with the registry on the confirmation mode");
        }
    }

    @Test
    void definitionsRenderInRegistryOrder() {
        List<String> expected = service.listActive().stream()
                .map(McpCapabilityView::capabilityKey).toList();
        List<String> actual = service.listRuntimeDefinitions().stream()
                .map(McpToolRuntimeDefinitionView::capabilityKey).toList();
        assertEquals(expected, actual, "the wire list must follow registry order, not hash order");
    }
}
