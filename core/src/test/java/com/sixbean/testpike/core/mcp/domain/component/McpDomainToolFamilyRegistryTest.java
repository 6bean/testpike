package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.core.token.domain.component.McpScopeRule;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the domain tool families (requirement, document, knowledge): every registered key
 * names a route a controller really serves, every scope belongs to the served vocabulary, and every
 * write row declares the idempotency obligation the gateway enforces.
 *
 * <p>The route check rebuilds each controller's effective path from its class-level prefix and the
 * per-method mapping, then matches the registered URL against that set with path variables treated
 * as wildcards. A registration that points at a route nobody serves is the failure mode this
 * guards: it would advertise a capability that answers 404 only after an agent tries to call it.
 */
class McpDomainToolFamilyRegistryTest {

    private static final List<String> FAMILY_FILES = List.of(
            "db/migration/V867__mcp_capability_requirement_tool_family.sql",
            "db/migration/V868__mcp_capability_document_tool_family.sql",
            "db/migration/V869__mcp_capability_knowledge_tool_family.sql",
            "db/migration/V872__mcp_capability_knowledge_search.sql",
            "db/migration/V873__mcp_capability_case_asset_tool_family.sql",
            "db/migration/V874__mcp_capability_execution_report_tool_family.sql",
            "db/migration/V878__mcp_capability_apitest_perf_tool_family.sql",
            "db/migration/V882__mcp_capability_appauto_mock_datafactory_tool_family.sql",
            "db/migration/V883__mcp_capability_ai_judge_market_tool_family.sql",
            "db/migration/V884__mcp_capability_project_cluster_schedule_system_tool_family.sql");

    /** Surefire runs inside the module directory, so repository paths resolve from the root found by ascending. */
    private static final Path REPOSITORY_ROOT = locateRepositoryRoot();

    private static final Map<String, Integer> EXPECTED_SIZE = Map.of(
            "V867__mcp_capability_requirement_tool_family.sql", 7,
            "V868__mcp_capability_document_tool_family.sql", 11,
            "V869__mcp_capability_knowledge_tool_family.sql", 3,
            "V872__mcp_capability_knowledge_search.sql", 1,
            "V873__mcp_capability_case_asset_tool_family.sql", 19,
            "V874__mcp_capability_execution_report_tool_family.sql", 15,
            "V878__mcp_capability_apitest_perf_tool_family.sql", 18,
            "V882__mcp_capability_appauto_mock_datafactory_tool_family.sql", 18,
            "V883__mcp_capability_ai_judge_market_tool_family.sql", 18,
            "V884__mcp_capability_project_cluster_schedule_system_tool_family.sql", 24);

    private static final Pattern TOOL_ROW = Pattern.compile(
            "\\(NULL, '([a-z][a-z0-9_.]*)', 2, 'mcp-capability',\\s*"
                    + "'((?:[^']|'')*)',\\s*'(\\{.*?\\})'::jsonb,\\s*1,\\s*"
                    + "jsonb_build_object\\('method', '([A-Z]+)', 'url', '([^']+)'\\), 3, 1, 0\\)",
            Pattern.DOTALL);

    private static final Pattern CAPABILITY_ROW = Pattern.compile(
            "\\('([a-z][a-z0-9_.]*)',\\s*"
                    + "\\(SELECT id FROM tp_tool WHERE project_id IS NULL AND name = '([a-z][a-z0-9_.]*)'\\),\\s*"
                    + "'([a-z.]+)',\\s*(?:NULL|'[a-z]+'),\\s*'([a-z]+)',\\s*(true|false),\\s*"
                    + "'([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*'([a-z]+)',\\s*(\\d+),\\s*'([a-z]+)'\\)");

    private static final Pattern CLASS_PREFIX = Pattern.compile("@RequestMapping\\(\"([^\"]+)\"\\)");

    private static final Pattern METHOD_MAPPING = Pattern.compile(
            "@(Get|Post|Put|Delete|Patch)Mapping(?:\\(\"([^\"]*)\"\\))?");

    @Test
    void everyFamilyRegistersTheRowsItsTaskNames() throws IOException {
        for (String file : FAMILY_FILES) {
            assertEquals(EXPECTED_SIZE.get(Path.of(file).getFileName().toString()),
                    capabilityRows(file).size(),
                    "unexpected row count in " + file);
        }
    }

    @Test
    void everyCapabilityKeyJoinsItsToolRowByName() throws IOException {
        for (String file : FAMILY_FILES) {
            Map<String, CapabilityRow> capabilities = capabilityRows(file);
            Map<String, ToolRow> tools = toolRows(file);
            assertEquals(new LinkedHashSet<>(tools.keySet()), new LinkedHashSet<>(capabilities.keySet()),
                    "capability rows and tool rows must name the same keys in " + file);
            for (CapabilityRow row : capabilities.values()) {
                assertEquals(row.key, row.toolName,
                        "capability " + row.key + " must bind the tool row that carries its name");
            }
        }
    }

    @Test
    void everyRegisteredScopeBelongsToTheServedVocabulary() throws IOException {
        for (String file : FAMILY_FILES) {
            for (CapabilityRow row : capabilityRows(file).values()) {
                assertTrue(McpScopeRule.isKnownScope(row.scope),
                        "capability " + row.key + " asks for scope " + row.scope
                                + ", which the token grammar does not serve");
            }
        }
    }

    @Test
    void everyWriteRowCarriesTheIdempotencyObligation() throws IOException {
        for (String file : FAMILY_FILES) {
            Map<String, ToolRow> tools = toolRows(file);
            for (CapabilityRow row : capabilityRows(file).values()) {
                boolean write = !"GET".equals(tools.get(row.key).method);
                assertEquals(write, row.idempotentRequired,
                        "capability " + row.key + " must declare idempotency exactly when it writes");
            }
        }
    }

    @Test
    void everyRegisteredRouteIsServedByAController() throws IOException {
        Set<String> served = servedRoutes();
        assertFalse(served.isEmpty(), "controller scan found no routes at all");
        for (String file : FAMILY_FILES) {
            Map<String, ToolRow> tools = toolRows(file);
            for (ToolRow row : tools.values()) {
                assertTrue(served.contains(normalize(row.url)),
                        "capability " + row.key + " points at " + row.url
                                + " but no controller serves that route");
            }
        }
    }

    @Test
    void titlesPagesAndOrderAreCompleteAndUnique() throws IOException {
        Set<Integer> sortNumbers = new LinkedHashSet<>();
        for (String file : FAMILY_FILES) {
            for (CapabilityRow row : capabilityRows(file).values()) {
                assertFalse(row.titleZh.isBlank(), "capability " + row.key + " lacks a Chinese title");
                assertFalse(row.titleEn.isBlank(), "capability " + row.key + " lacks an English title");
                assertTrue(row.pageAnchor.startsWith("/"),
                        "capability " + row.key + " needs a page anchor an operator can open");
                assertTrue(sortNumbers.add(row.sortNo),
                        "sort number " + row.sortNo + " repeats at capability " + row.key);
            }
        }
    }

    private Map<String, ToolRow> toolRows(String file) throws IOException {
        String sql = read(file);
        String toolSection = section(sql, "INSERT INTO tp_tool", "INSERT INTO tp_mcp_capability");
        Map<String, ToolRow> rows = new LinkedHashMap<>();
        Matcher matcher = TOOL_ROW.matcher(toolSection);
        while (matcher.find()) {
            rows.put(matcher.group(1), new ToolRow(matcher.group(1), matcher.group(4), matcher.group(5)));
        }
        return rows;
    }

    private Map<String, CapabilityRow> capabilityRows(String file) throws IOException {
        String sql = read(file);
        String capabilitySection = section(sql, "INSERT INTO tp_mcp_capability", "ON CONFLICT (capability_key)");
        Map<String, CapabilityRow> rows = new LinkedHashMap<>();
        Matcher matcher = CAPABILITY_ROW.matcher(capabilitySection);
        while (matcher.find()) {
            rows.put(matcher.group(1), new CapabilityRow(
                    matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4),
                    Boolean.parseBoolean(matcher.group(5)), matcher.group(6),
                    matcher.group(7), matcher.group(8), Integer.parseInt(matcher.group(10))));
        }
        return rows;
    }

    private Set<String> servedRoutes() throws IOException {
        List<Path> controllers = new ArrayList<>();
        for (String root : List.of("core/src/main", "admin/src/main", "api/src/main", "ai-service/src/main")) {
            try (Stream<Path> stream = Files.walk(REPOSITORY_ROOT.resolve(root))) {
                stream.filter(p -> p.getFileName().toString().endsWith("Controller.java")).forEach(controllers::add);
            }
        }
        Set<String> routes = new LinkedHashSet<>();
        for (Path controller : controllers) {
            String body = Files.readString(controller);
            Matcher prefix = CLASS_PREFIX.matcher(body);
            String base = prefix.find() ? prefix.group(1) : "";
            Matcher mapping = METHOD_MAPPING.matcher(body);
            while (mapping.find()) {
                String tail = mapping.group(2) == null ? "" : mapping.group(2);
                routes.add(normalize(join(base, tail)));
            }
        }
        return routes;
    }

    private String join(String base, String tail) {
        if (tail.startsWith("/internal") || tail.startsWith("/api/") || tail.startsWith("/open/")) {
            return tail;
        }
        String left = base.endsWith("/") && !base.isEmpty() ? base.substring(0, base.length() - 1) : base;
        String right = tail.isEmpty() || tail.startsWith("/") ? tail : "/" + tail;
        return left + right;
    }

    private String normalize(String path) {
        return path.replaceAll("\\{[^}]*\\}", "{}").replaceAll("/+$", "");
    }

    private String section(String sql, String from, String to) {
        int start = sql.indexOf(from);
        int end = sql.indexOf(to, start + from.length());
        return end < 0 ? sql.substring(start) : sql.substring(start, end);
    }

    private String read(String relative) throws IOException {
        Path path = REPOSITORY_ROOT.resolve(relative);
        assertTrue(Files.exists(path), "expected file " + relative + " under the repository root");
        return Files.readString(path);
    }

    private static Path locateRepositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isDirectory(candidate.resolve("db/migration"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("repository root with db/migration not found above the working directory");
    }

    private record ToolRow(String key, String method, String url) {
    }

    private record CapabilityRow(String key, String toolName, String scope, String confirmMode,
                                 boolean idempotentRequired, String pageAnchor, String titleZh,
                                 String titleEn, int sortNo) {
    }
}
