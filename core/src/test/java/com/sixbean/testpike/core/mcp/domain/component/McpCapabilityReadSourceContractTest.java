package com.sixbean.testpike.core.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the capability read face taking endpoint facts from the tool row.
 *
 * <p>The extension table owns grant scope, confirmation mode, page anchor and exposure
 * state only. Method, path, request schema and the write class belong to the tool row and
 * to the endpoint catalog; a query that still selects them from the extension table is a
 * second declaration that goes stale the moment a route changes, so it goes red here.
 */
class McpCapabilityReadSourceContractTest {

    private static final Path SERVICE = Path.of(
            "core/src/main/java/com/sixbean/testpike/core/mcp/domain/service/impl/McpCapabilityServiceImpl.java");

    private static final Path CATALOG = Path.of(
            "core/src/main/java/com/sixbean/testpike/core/apiaccess/domain/component/ApiEndpointCatalog.java");

    @Test
    void endpointFactsComeFromTheJoinedToolRow() throws IOException {
        String source = McpSourceFiles.read(SERVICE);

        assertTrue(source.contains("JOIN tp_tool"),
                "read face must join tp_tool for endpoint facts instead of reading a second copy");
        assertTrue(source.contains("t.exec_spec->>'method'"),
                "HTTP method must derive from the tool row's exec_spec");
        assertTrue(source.contains("t.exec_spec->>'url'"),
                "path must derive from the tool row's exec_spec");
        assertTrue(source.contains("t.input_schema"),
                "request schema must derive from the tool row's input_schema");

        assertFalse(source.contains("c.method") || source.contains("c.path")
                        || source.contains("c.request_schema") || source.contains("c.write_flag"),
                "extension columns method/path/request_schema/write_flag must not be read any more");
    }

    @Test
    void writeClassComesFromTheEndpointCatalogOnly() throws IOException {
        String source = McpSourceFiles.read(SERVICE);

        assertTrue(source.contains("ApiEndpointCatalog"),
                "write class must be read from the endpoint catalog, the single classification source");
        assertTrue(source.contains("writeClass()"),
                "write class must be taken from the catalog entry, not recomputed from method names");
        assertFalse(source.contains("\"POST\"") || source.contains("\"PUT\"") || source.contains("\"DELETE\""),
                "a local set of write method names would be a second classification source");
    }

    @Test
    void catalogStillOwnsTheWriteClassification() throws IOException {
        assertTrue(McpSourceFiles.exists(CATALOG),
                "the endpoint catalog is the single source the read face must consume");
    }

}
