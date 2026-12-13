package com.sixbean.testpike.api.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scope matrix contract: for every scope the token grammar serves, the tool face a token
 * holding exactly that scope sees must equal the registry rows carrying that scope plus the
 * discovery family (the documented auto-widen), with no other row on the wire.
 *
 * <p>Every expected set is derived from the migration seeds, never from a literal list kept
 * here: the registry rows come from the shared seed fixture and the scope roster is read from
 * the core grammar source, the same pair of authored files the deployment replays. A family
 * that adds tools or scopes re-drifts this table only if the two sources disagree, which is
 * exactly what this contract must fail on.
 *
 * <p>Write-class tools are asserted through their listing visibility (the issue-door face)
 * only; nothing here invokes a tool, so the matrix never spends quota.
 */
class McpScopeVisibilityMatrixContractTest {

    /** Source of the closed scope vocabulary; the core grammar class is the authority. */
    private static final String SCOPE_RULE_SOURCE =
            "core/src/main/java/com/sixbean/testpike/core/token/domain/component/McpScopeRule.java";

    private static final Pattern KNOWN_SCOPES_BLOCK = Pattern.compile(
            "KNOWN_SCOPES\\s*=\\s*List\\.of\\(([\\s\\S]*?)\\);");

    /** Java string literals in the roster block (double quotes, the authored shape). */
    private static final Pattern STRING_LITERAL = Pattern.compile("\"([^\"]+)\"");

    private final List<McpToolDefinition> registry = McpToolSeedFixture.fullDefinitions();
    private final Map<String, McpToolDefinition> byName = registry.stream()
            .collect(Collectors.toMap(McpToolDefinition::name, Function.identity(),
                    (older, newer) -> newer, java.util.LinkedHashMap::new));
    private final McpToolVisibilityFilter filter =
            new McpToolVisibilityFilter(McpToolSeedFixture.fullCatalog());

    /** Names the filter serves to a token carrying exactly the given scopes. */
    private Set<String> visibleNames(List<String> scopes, boolean readonly) {
        return filter.visibleFor(scopes, readonly).stream()
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
    }

    /** Registry rows for one scope plus the discovery family, the documented cell rule. */
    private Set<String> expectedCell(String scope) {
        return byName.values().stream()
                .filter(t -> t.requiredScope().equals(scope)
                        || t.requiredScope().equals(McpToolCatalog.SCOPE_DISCOVER))
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
    }

    private static Set<String> parsedScopeRoster() {
        String source;
        try {
            source = McpToolSeedFixture.readRepoFile(SCOPE_RULE_SOURCE);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        Matcher block = KNOWN_SCOPES_BLOCK.matcher(source);
        assertTrue(block.find(), "the core scope grammar must declare a KNOWN_SCOPES roster");
        Matcher literal = STRING_LITERAL.matcher(block.group(1));
        Set<String> roster = new LinkedHashSet<>();
        while (literal.find()) {
            roster.add(literal.group(1));
        }
        assertFalse(roster.isEmpty(), "scope roster parsed empty (dead probe)");
        return roster;
    }

    @Test
    void registryIsPopulatedAndEveryRowScopeStaysInsideTheTokenGrammar() {
        // population floor: census counted 67 registered rows before the newest families, a
        // silent zero-collect probe must never read as green (R43 dead-branch rule)
        assertTrue(registry.size() >= 60, "registry face collected " + registry.size() + " rows");
        assertFalse(registry.size() >= 200,
                "seed parse looks over-collected, the fixture pattern family probably matched a non-registry row");
        Set<String> roster = parsedScopeRoster();
        Map<String, List<String>> outside = byName.values().stream()
                .filter(t -> !roster.contains(t.requiredScope()))
                .collect(Collectors.groupingBy(McpToolDefinition::requiredScope,
                        Collectors.mapping(McpToolDefinition::name, Collectors.toList())));
        assertTrue(outside.isEmpty(),
                "registry rows carry scopes the token grammar cannot grant, so no token can"
                        + " ever address these tools: " + outside);
    }

    @Test
    void everyRosterScopeCellServesExactlyItsRowsPlusTheDiscoveryFamily() {
        for (String scope : parsedScopeRoster()) {
            assertEquals(expectedCell(scope), visibleNames(List.of(scope), false),
                    "cell mismatch for a token holding only " + scope);
        }
    }

    @Test
    void familyWildcardCellsAddressTheirWholeFamily() {
        Set<String> all = byName.keySet();
        assertEquals(all, visibleNames(List.of("mcp.*"), false),
                "the whole-family wildcard must address every registered tool");
        Set<String> reviewFamily = byName.values().stream()
                .filter(t -> t.requiredScope().equals("mcp.review")
                        || t.requiredScope().startsWith("mcp.review."))
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        Set<String> expected = new LinkedHashSet<>(reviewFamily);
        byName.values().stream()
                .filter(t -> t.requiredScope().equals(McpToolCatalog.SCOPE_DISCOVER))
                .map(McpToolDefinition::name)
                .forEach(expected::add);
        assertEquals(expected, visibleNames(List.of("mcp.review.*"), false),
                "the review-family wildcard must cover the confirm sub-scope rows too");
    }

    @Test
    void ciLiteralSeesNothingOnTheToolFace() {
        assertTrue(visibleNames(List.of("ci"), false).isEmpty(),
                "the CI literal is outside the mcp family, so the tool face must stay closed to it");
        assertTrue(visibleNames(List.of(), false).isEmpty());
    }

    @Test
    void readOnlyCellDropsExactlyTheWriteRows() {
        for (String scope : parsedScopeRoster()) {
            Set<String> open = visibleNames(List.of(scope), false);
            Set<String> readOnly = visibleNames(List.of(scope), true);
            Set<String> writes = open.stream()
                    .map(byName::get)
                    .filter(McpToolDefinition::writeTool)
                    .map(McpToolDefinition::name)
                    .collect(Collectors.toSet());
            Set<String> reopened = new java.util.HashSet<>(readOnly);
            reopened.addAll(writes);
            assertEquals(open, reopened,
                    "read-only mode must hide exactly the write rows for " + scope);
            assertTrue(readOnly.stream().map(byName::get).noneMatch(McpToolDefinition::writeTool),
                    "a read-only token still sees a write tool for " + scope);
        }
    }

    @Test
    void pinAllowlistOnlyNarrowsNeverWidens() {
        String scope = "mcp.read";
        Set<String> cell = visibleNames(List.of(scope), false);
        assertFalse(cell.isEmpty(), "the read cell is empty, the fixture lost its rows");
        assertTrue(filter.visibleFor(List.of(scope), false, List.of(), List.of("no.such_tool"))
                .isEmpty(), "an allowlist tick for an unreachable tool must not serve anything");
        List<String> pinned = cell.stream().sorted().limit(2).toList();
        assertEquals(Set.copyOf(pinned),
                filter.visibleFor(List.of(scope), false, List.of(), pinned).stream()
                        .map(McpToolDefinition::name).collect(Collectors.toSet()),
                "a pinned subset of reachable tools must serve exactly that subset");
    }
}
