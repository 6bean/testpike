package com.sixbean.testpike.core.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the capability registry being a one-to-one extension of the tool
 * registry instead of a second declaration of the same endpoints.
 *
 * <p>The registry may only carry what the tool row cannot express (grant scope,
 * confirmation mode, page anchor, exposure state). Endpoint, request schema and
 * write flag stay on {@code tp_tool} and the extension joins to it by
 * {@code tool_id}; a migration that copies those fields back into the extension
 * table would recreate the drift this shape exists to remove, so it goes red here.
 */
class McpCapabilityToolExtensionContractTest {

    private static final Path EXTENSION_MIGRATION =
            Path.of("db/migration/V861__mcp_capability_tool_extension.sql");

    /** Migration that retires the columns the extension used to re-declare. */
    private static final Path RETIRE_MIGRATION =
            Path.of("db/migration/V862__mcp_capability_drop_redeclared_endpoint_facts.sql");

    /** Read face that must take endpoint facts from the joined tool row. */
    private static final Path READ_FACE = Path.of(
            "core/src/main/java/com/sixbean/testpike/core/mcp/domain/service/impl/McpCapabilityServiceImpl.java");

    /** Fields the extension is allowed to own; everything else derives from the tool row. */
    private static final Set<String> EXTENSION_ONLY_COLUMNS = new LinkedHashSet<>(List.of(
            "tool_id", "scope", "confirm_mode", "page_anchor", "expose_status"));

    /** Fields whose re-declaration in the extension migration means a second source. */
    private static final Set<String> DERIVED_COLUMNS = new LinkedHashSet<>(List.of(
            "method", "path", "request_schema", "write_flag"));

    private static final Pattern ADD_COLUMN = Pattern.compile(
            "ADD\\s+COLUMN\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-z][a-z0-9_]*)",
            Pattern.CASE_INSENSITIVE);

    @Test
    void extensionMigrationJoinsToolRegistryInsteadOfRedeclaringEndpoints() throws IOException {
        String sql = McpSourceFiles.read(EXTENSION_MIGRATION);

        assertTrue(sql.contains("REFERENCES tp_tool"),
                "extension table must declare a foreign key to tp_tool");
        assertTrue(sql.contains("FROM tp_mcp_capability"),
                "tool rows must be back-filled from the capability rows already in the registry");

        Matcher matcher = ADD_COLUMN.matcher(sql);
        Set<String> added = new LinkedHashSet<>();
        while (matcher.find()) {
            added.add(matcher.group(1).toLowerCase());
        }
        assertTrue(added.contains("tool_id"), "extension must add the tool_id join column");
        assertTrue(added.contains("expose_status"), "extension must own the exposure state");

        Set<String> unexpected = new LinkedHashSet<>(added);
        unexpected.removeAll(EXTENSION_ONLY_COLUMNS);
        assertTrue(unexpected.isEmpty(),
                "extension migration may only add " + EXTENSION_ONLY_COLUMNS + ", found " + unexpected);

        for (String derived : DERIVED_COLUMNS) {
            assertFalse(added.contains(derived),
                    "column " + derived + " must stay on tp_tool, not be re-declared by the extension");
        }
    }

    @Test
    void everyActiveCapabilityRowIsBoundToOneToolRow() throws IOException {
        String sql = McpSourceFiles.read(EXTENSION_MIGRATION);

        assertTrue(sql.toUpperCase().contains("SET NOT NULL"),
                "tool_id must be enforced as required once every row is bound");
        assertTrue(sql.contains("INSERT INTO tp_tool"),
                "the migration must migrate the existing capabilities into the tool registry");
        assertTrue(sql.contains("jsonb_build_object"),
                "endpoint fields must be derived from the capability row into exec_spec, not re-stored");
    }

    @Test
    void derivedEndpointFactsAreRetiredFromTheExtensionTable() throws IOException {
        String sql = McpSourceFiles.read(RETIRE_MIGRATION).toUpperCase();

        for (String derived : DERIVED_COLUMNS) {
            assertTrue(sql.contains("DROP COLUMN IF EXISTS " + derived.toUpperCase()),
                    "the retire migration must drop the re-declared column " + derived
                            + " so the tool row stays its only home");
        }
    }

    @Test
    void readFaceTakesEndpointFactsFromTheJoinedToolRow() throws IOException {
        String source = McpSourceFiles.read(READ_FACE);

        assertTrue(source.contains("t.exec_spec->>'method'"),
                "method must come from the joined tool row exec_spec");
        assertTrue(source.contains("t.exec_spec->>'url'"),
                "path must come from the joined tool row exec_spec");
        assertTrue(source.contains("t.input_schema"),
                "request schema must come from the joined tool row input_schema");
        for (String derived : DERIVED_COLUMNS) {
            assertFalse(source.contains("c." + derived),
                    "read face must not take " + derived + " from the extension row");
        }
    }

}
