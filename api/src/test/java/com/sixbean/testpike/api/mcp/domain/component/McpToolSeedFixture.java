package com.sixbean.testpike.api.mcp.domain.component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rebuilds the external tool face from the seeded registry rows, so module tests exercise the same
 * definitions the deployment serves instead of a second copy kept in test code.
 *
 * <p>Two sources, both the authored ones: the capability seed carries name, write class and scope;
 * the runtime backfill carries the outward prose and the declared request schema.
 */
final class McpToolSeedFixture {

    private static final String CAPABILITY_SEED = "db/migration/V859__mcp_capability_seed.sql";
    private static final String RUNTIME_BACKFILL =
            "db/migration/V863__mcp_tool_runtime_definition_backfill.sql";
    /**
     * The discovery family registers itself in the same registry: the tool rows carry prose and
     * request schema, the capability extension rows carry the scope. Read from the authored file so
     * the fixture matches what a deployment serves.
     */
    private static final List<String> DOOR_FILES = List.of(
            "db/migration/V864__mcp_capability_discovery_doors.sql",
            "db/migration/V865__mcp_capability_invoke_registration.sql");

    private static final Pattern DISCOVERY_TOOL_ROW = Pattern.compile(
            "\\(NULL, '([a-z][a-z0-9_.]*)', 2, 'mcp-capability',\\s*'([^']*)',\\s*'(\\{[\\s\\S]*?\\})'::jsonb,"
                    + "\\s*1, jsonb_build_object\\('method', '([A-Z]+)'");

    private static final Pattern DISCOVERY_SCOPE_ROW = Pattern.compile(
            "\\('([a-z][a-z0-9_.]*)',\\s*\\(SELECT id FROM tp_tool WHERE project_id IS NULL AND name ="
                    + " '([a-z][a-z0-9_.]*)'\\),\\s*'([a-z.]+)'");

    private static final Pattern SEED_ROW = Pattern.compile(
            "\\('([a-z][a-z0-9_.]*)',\\s*'[A-Z]+',\\s*'[^']*',\\s*'[^']*',\\s*(true|false),\\s*'([a-z.]+)'");

    private static final Pattern BACKFILL_ROW = Pattern.compile(
            "SET description = \\$runtime\\$(.*?)\\$runtime\\$[\\s\\S]*?"
                    + "input_schema = \\$schema\\$(.*?)\\$schema\\$[\\s\\S]*?"
                    + "capability_key = '([a-z][a-z0-9_.]*)'");

    private McpToolSeedFixture() {
    }

    /** A catalog served from the seeded rows with a wide window (tests never need a refresh). */
    static McpToolCatalog catalog() {
        return new McpToolCatalog(McpToolSeedFixture::definitions, () -> 300L);
    }

    /**
     * The complete registry face: every capability row the family migrations declare, newest
     * file wins per key. Same patterns and shapes as {@link #definitions()}, applied across all
     * seed files in version order instead of only the founding four, so scope-matrix style
     * contracts read exactly what a deployment replays without a second parser.
     */
    static McpToolCatalog fullCatalog() {
        return new McpToolCatalog(McpToolSeedFixture::fullDefinitions, () -> 300L);
    }

    static List<McpToolDefinition> fullDefinitions() {
        try {
            Map<String, String[]> seedMeta = new LinkedHashMap<>();
            Matcher seed = SEED_ROW.matcher(readRepoFile(CAPABILITY_SEED));
            while (seed.find()) {
                seedMeta.put(seed.group(1), new String[] {seed.group(2), seed.group(3)});
            }
            Map<String, McpToolDefinition> definitions = new LinkedHashMap<>();
            Matcher backfill = BACKFILL_ROW.matcher(readRepoFile(RUNTIME_BACKFILL));
            while (backfill.find()) {
                String key = backfill.group(3);
                String[] row = seedMeta.get(key);
                if (row == null) {
                    continue;
                }
                definitions.put(key, new McpToolDefinition(key, backfill.group(1),
                        Boolean.parseBoolean(row[0]), row[1], backfill.group(2)));
            }
            Map<String, String> doorScopes = new LinkedHashMap<>();
            for (Path file : capabilitySeedFiles()) {
                String sql = Files.readString(file);
                Matcher scopeRow = DISCOVERY_SCOPE_ROW.matcher(sql);
                while (scopeRow.find()) {
                    doorScopes.put(scopeRow.group(2), scopeRow.group(3));
                }
                Matcher discovery = DISCOVERY_TOOL_ROW.matcher(sql);
                while (discovery.find()) {
                    String key = discovery.group(1);
                    String scope = doorScopes.get(key);
                    if (scope == null) {
                        continue;
                    }
                    definitions.put(key, new McpToolDefinition(key, discovery.group(2),
                            !"GET".equals(discovery.group(4)), scope, discovery.group(3)));
                }
            }
            return List.copyOf(definitions.values());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /**
     * Migration files declaring registry rows, ordered by numeric version so a later family
     * overwrites an earlier declaration of the same key exactly like the replay does.
     */
    private static List<Path> capabilitySeedFiles() throws IOException {
        Path dir = repoRoot().resolve("db/migration");
        List<Path> files = new java.util.ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.filter(p -> {
                        String name = p.getFileName().toString();
                        if (!name.matches("V\\d++__.*\\.sql")) {
                            return false;
                        }
                        try {
                            return Files.readString(p).contains("INSERT INTO tp_mcp_capability");
                        } catch (IOException ex) {
                            throw new UncheckedIOException(ex);
                        }
                    })
                    .sorted(java.util.Comparator.comparingLong(
                            p -> Long.parseLong(p.getFileName().toString().split("__")[0].substring(1))))
                    .forEach(files::add);
        }
        if (files.size() < 4) {
            throw new IllegalStateException("capability seed scan found " + files.size()
                    + " files, the registry families were not collected (dead probe)");
        }
        return files;
    }

    static List<McpToolDefinition> definitions() {
        try {
            Map<String, String[]> rows = new LinkedHashMap<>();
            Matcher seed = SEED_ROW.matcher(readRepoFile(CAPABILITY_SEED));
            while (seed.find()) {
                rows.put(seed.group(1), new String[] {seed.group(2), seed.group(3)});
            }
            Map<String, McpToolDefinition> definitions = new LinkedHashMap<>();
            Matcher backfill = BACKFILL_ROW.matcher(readRepoFile(RUNTIME_BACKFILL));
            while (backfill.find()) {
                String key = backfill.group(3);
                String[] row = rows.get(key);
                if (row == null) {
                    continue;
                }
                definitions.put(key, new McpToolDefinition(key, backfill.group(1),
                        Boolean.parseBoolean(row[0]), row[1], backfill.group(2)));
            }
            Map<String, String> doorScopes = new LinkedHashMap<>();
            for (String doorFile : DOOR_FILES) {
                String sql = readRepoFile(doorFile);
                Matcher scopeRow = DISCOVERY_SCOPE_ROW.matcher(sql);
                while (scopeRow.find()) {
                    doorScopes.put(scopeRow.group(2), scopeRow.group(3));
                }
                Matcher discovery = DISCOVERY_TOOL_ROW.matcher(sql);
                while (discovery.find()) {
                    String key = discovery.group(1);
                    String scope = doorScopes.get(key);
                    if (scope == null) {
                        continue;
                    }
                    definitions.put(key, new McpToolDefinition(key, discovery.group(2),
                            !"GET".equals(discovery.group(4)), scope, discovery.group(3)));
                }
            }
            return List.copyOf(definitions.values());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /**
     * Resolve the repository root by walking up until the migration folder is visible, so the
     * fixture works from the module directory (surefire) and from the repo root alike.
     */
    static String readRepoFile(String repoRelative) throws IOException {
        return Files.readString(repoRoot().resolve(repoRelative));
    }

    private static Path repoRoot() throws IOException {
        java.nio.file.Path cursor = java.nio.file.Path.of("").toAbsolutePath();
        while (cursor != null && !Files.isDirectory(cursor.resolve("db/migration"))) {
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            throw new IllegalStateException("repository root not found");
        }
        return cursor;
    }
}
