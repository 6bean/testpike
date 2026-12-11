package com.sixbean.testpike.core.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the capability registry foundation: the table shape, the seed agreeing
 * with the tool surface the gateway really dispatches, and the registration DSL
 * refusing every shape it is meant to refuse.
 *
 * <p>The seed check is a cross-source comparison on purpose — the registry rows and
 * the gateway dispatch list are two artefacts that must name exactly the same
 * capabilities, so drift on either side goes red here instead of surfacing as an
 * agent calling a capability the platform no longer serves.
 */
class McpCapabilityRegistryContractTest {

    private static final Set<String> REQUIRED_COLUMNS = new LinkedHashSet<>(List.of(
            "capability_key", "method", "path", "request_schema", "write_flag", "scope",
            "rbac_domain", "confirm_mode", "idempotent_required", "page_anchor",
            "title_zh", "title_en", "status", "sort_no"));

    private static final Pattern COLUMN_LINE =
            Pattern.compile("^\\s{4}([a-z][a-z0-9_]*)\\s+(?:bigserial|varchar|text|boolean|integer|timestamptz)",
                    Pattern.MULTILINE);

    private static final Pattern SEED_ROW = Pattern.compile(
            "\\('([a-z][a-z0-9_.]*)',\\s*'([A-Z]+)',\\s*'([^']+)',\\s*'\\{[^']*\\}',\\s*(true|false),\\s*"
                    + "'([a-z.]+)',\\s*'([a-z]+)',\\s*'([a-z]+)',\\s*(true|false),\\s*(?:NULL|'[^']*'),\\s*"
                    + "'[^']+',\\s*'[^']+',\\s*'[a-z]+',\\s*(\\d+)\\)");

    // The gateway dispatches through a route map (a former switch was refactored
    // away); the seed side aggregates every capability family migration instead
    // of the first one, so a new family lands without re-pinning this pattern.
    private static final Pattern GATEWAY_ROUTE =
            Pattern.compile("routes\\.put\\(\"([a-z][a-z0-9_.]*)\"");
    private static final Pattern SEEDED_KEY = Pattern.compile("\\('([a-z][a-z0-9_.]*)',");

    private static final Pattern CATALOG_TOKEN_TOOL =
            Pattern.compile("TOOL_TOKENS_USAGE = \"([a-z][a-z0-9_.]*)\"");

    @Test
    void registryTableDeclaresEveryGovernanceColumn() throws IOException {
        String ddl = read("db/migration/V858__mcp_capability_registry.sql");
        Matcher matcher = COLUMN_LINE.matcher(ddl);
        Set<String> declared = new LinkedHashSet<>();
        while (matcher.find()) {
            declared.add(matcher.group(1));
        }
        assertTrue(declared.containsAll(REQUIRED_COLUMNS),
                "capability registry table is missing columns: " + difference(REQUIRED_COLUMNS, declared));
        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS tp_mcp_capability"),
                "migration must create the registry table under the if-not-exists guard");
    }

    @Test
    void seedCoversEveryToolTheGatewayDispatches() throws IOException {
        Map<String, String[]> seeded = seedRows();
        Set<String> declared = allSeededCapabilityKeys();
        Set<String> dispatched = new LinkedHashSet<>(gatewayToolKeys());
        dispatched.add(catalogTokenUsageTool());

        assertTrue(declared.containsAll(dispatched),
                "every tool the gateway dispatches must be a declared capability; missing: "
                        + difference(dispatched, declared));
        assertFalse(declared.isEmpty(), "capability family migrations must declare capabilities");

        for (Map.Entry<String, String[]> row : seeded.entrySet()) {
            String key = row.getKey();
            String method = row.getValue()[0];
            String path = row.getValue()[1];
            String scope = row.getValue()[2];
            String confirmMode = row.getValue()[3];
            boolean writeFlag = Boolean.parseBoolean(row.getValue()[4]);
            boolean idempotentRequired = Boolean.parseBoolean(row.getValue()[5]);

            assertTrue(McpCapabilityDslValidator.METHODS.contains(method), key + " carries unknown method " + method);
            assertTrue(path.startsWith("/internal/"), key + " must bind an internal endpoint, found " + path);
            assertTrue(com.sixbean.testpike.core.token.domain.component.McpScopeRule.isLegalScope(scope),
                    key + " carries a scope outside the token scope domain: " + scope);
            assertTrue(McpCapabilityDslValidator.CONFIRM_MODES.contains(confirmMode),
                    key + " carries unknown confirmation mode " + confirmMode);
            assertTrue(!writeFlag || idempotentRequired,
                    key + " changes data without an idempotency requirement");
        }
    }

    @Test
    void readFaceSelectsFromTheRegistryTable() throws IOException {
        String impl = read("core/src/main/java/com/sixbean/testpike/core/mcp/domain/service/impl/"
                + "McpCapabilityServiceImpl.java");
        assertTrue(impl.contains("tp_mcp_capability"),
                "the read face must be backed by the registry table, not a second list in code");
    }

    @Test
    void externalToolFaceIsRenderedFromTheRegistryInsteadOfCode() throws IOException {
        String catalog = read("api/src/main/java/com/sixbean/testpike/api/mcp/domain/component/"
                + "McpToolCatalog.java");
        assertFalse(catalog.contains("new McpToolDefinition("),
                "the api module must not carry a tool list of its own — definitions come from the "
                        + "registry rows, so the wire face cannot drift from what the platform serves");
        String client = read("api/src/main/java/com/sixbean/testpike/api/mcp/infrastructure/remote/"
                + "RestMcpToolDefinitionClient.java");
        assertTrue(client.contains("/internal/mcp-tools/definitions"),
                "the external tool face must read the runtime definition door served from the rows");
    }

    @Test
    void registrationDslRefusesUnknownEndpointNonObjectSchemaAndForeignScope() {
        McpCapabilityDslValidator validator =
                new McpCapabilityDslValidator(key -> "GET /internal/cases".equals(key));

        McpCapabilityValidationResult accepted = validator.validate(
                new McpCapabilityDraft("get_cases", "GET", "/internal/cases", "{\"type\":\"object\"}",
                        false, "mcp.read", "cases", "none", false, "/cases", "查询用例列表", // no-cjk-keep: fixture carries the registry title_zh value verbatim
                        "List cases", "active"));
        assertTrue(accepted.valid(), "a well-formed draft must pass: " + accepted.violations());

        McpCapabilityValidationResult unknownPath = validator.validate(
                new McpCapabilityDraft("get_cases", "GET", "/internal/nowhere", "{\"type\":\"object\"}",
                        false, "mcp.read", "cases", "none", false, null, "查询用例列表", // no-cjk-keep: fixture carries the registry title_zh value verbatim
                        "List cases", "active"));
        assertFalse(unknownPath.valid());
        assertTrue(unknownPath.violations().contains("path_not_registered"),
                "an endpoint the catalog does not serve must be refused: " + unknownPath.violations());

        McpCapabilityValidationResult arrayRoot = validator.validate(
                new McpCapabilityDraft("get_cases", "GET", "/internal/cases", "[1,2]",
                        false, "mcp.read", "cases", "none", false, null, "查询用例列表", // no-cjk-keep: fixture carries the registry title_zh value verbatim
                        "List cases", "active"));
        assertTrue(arrayRoot.violations().contains("schema_root_not_object"),
                "a schema whose root is not an object must be refused: " + arrayRoot.violations());

        McpCapabilityValidationResult foreignScope = validator.validate(
                new McpCapabilityDraft("get_cases", "GET", "/internal/cases", "{\"type\":\"object\"}",
                        false, "read", "cases", "none", false, null, "查询用例列表", // no-cjk-keep: fixture carries the registry title_zh value verbatim
                        "List cases", "active"));
        assertTrue(foreignScope.violations().contains("scope_not_registered"),
                "a scope outside the token domain must be refused: " + foreignScope.violations());

        McpCapabilityValidationResult writeWithoutIdempotency = validator.validate(
                new McpCapabilityDraft("create_case", "POST", "/internal/cases", "{\"type\":\"object\"}",
                        true, "mcp.case", "cases", "none", false, null, "新建用例", // no-cjk-keep: fixture carries the registry title_zh value verbatim
                        "Create case", "active"));
        assertTrue(writeWithoutIdempotency.violations().contains("write_without_idempotency"),
                "a write capability must require an idempotency key: " + writeWithoutIdempotency.violations());
    }

    private static Map<String, String[]> seedRows() throws IOException {
        String seed = read("db/migration/V859__mcp_capability_seed.sql");
        Matcher matcher = SEED_ROW.matcher(seed);
        Map<String, String[]> rows = new LinkedHashMap<>();
        while (matcher.find()) {
            rows.put(matcher.group(1), new String[] {
                    matcher.group(2), matcher.group(3), matcher.group(5), matcher.group(7),
                    matcher.group(4), matcher.group(8)});
        }
        return rows;
    }

    private static Set<String> gatewayToolKeys() throws IOException {
        String gateway = read("api/src/main/java/com/sixbean/testpike/api/mcp/infrastructure/remote/"
                + "RestMcpToolGateway.java");
        Matcher matcher = GATEWAY_ROUTE.matcher(gateway);
        Set<String> keys = new LinkedHashSet<>();
        while (matcher.find()) {
            keys.add(matcher.group(1));
        }
        return keys;
    }

    /** Capability keys declared by every family migration, not just the first seed. */
    private static Set<String> allSeededCapabilityKeys() throws IOException {
        Path dir = Files.exists(Path.of("db/migration")) ? Path.of("db/migration")
                : Path.of("..", "db/migration");
        java.io.File[] files = dir.toFile().listFiles((d, name) -> name.endsWith(".sql"));
        Set<String> keys = new LinkedHashSet<>();
        if (files == null) {
            return keys;
        }
        java.util.Arrays.sort(files);
        for (java.io.File file : files) {
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            Matcher block = Pattern.compile("INSERT INTO tp_mcp_capability[^;]*;",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
            while (block.find()) {
                Matcher key = SEEDED_KEY.matcher(block.group());
                while (key.find()) {
                    keys.add(key.group(1));
                }
            }
        }
        return keys;
    }

    private static String catalogTokenUsageTool() throws IOException {
        String catalog = read("api/src/main/java/com/sixbean/testpike/api/mcp/domain/component/McpToolCatalog.java");
        Matcher matcher = CATALOG_TOKEN_TOOL.matcher(catalog);
        assertTrue(matcher.find(), "tool catalog must declare the token usage tool literal");
        return matcher.group(1);
    }

    private static String difference(Set<String> required, Set<String> declared) {
        Set<String> missing = new LinkedHashSet<>(required);
        missing.removeAll(declared);
        return missing.toString();
    }

    /** Surefire runs from the module directory; both layouts are resolved. */
    private static String read(String repoRelative) throws IOException {
        Path direct = Path.of(repoRelative);
        if (Files.exists(direct)) {
            return Files.readString(direct);
        }
        return Files.readString(Path.of("..").resolve(repoRelative));
    }
}
