package com.sixbean.testpike.api.mcp.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class McpToolVisibilityFilterTest {

    /** The discovery family any token holding an mcp scope can address (keyed on scope, no name list);
     *  invoke_capability joins it since its V865 registration door row carries mcp.discover. */
    private static final Set<String> DISCOVERY_TOOLS =
            Set.of("list_capabilities", "search_capabilities", "describe_capability", "invoke_capability");

    private final McpToolCatalog catalog = McpToolSeedFixture.catalog();
    private final McpToolVisibilityFilter filter = new McpToolVisibilityFilter(catalog);

    private Set<String> names(List<String> scopes, boolean readonly) {
        return filter.visibleFor(scopes, readonly).stream()
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
    }

    @Test
    void 三scope齐全_非只读_十二件全可见() {
        assertEquals(16, names(List.of("mcp.case", "mcp.mock", "mcp.read"), false).size());
    }

    @Test
    void 仅mcp_read_scope_全部写件从列表消失含mock写件() {
        Set<String> visible = names(List.of("mcp.read"), false);
        assertEquals(Set.of("list_requirements", "get_cases", "get_script", "get_exec_result",
                "list_mock_spaces", "inspect_mock_hits", "tokens.usage",
                "list_capabilities", "search_capabilities", "describe_capability",
                "invoke_capability"), visible);
    }

    @Test
    void 仅mcp_case_scope_读件与mock族从列表消失() {
        Set<String> visible = names(List.of("mcp.case"), false);
        assertEquals(Set.of("create_case", "delete_case", "tag_case",
                "list_capabilities", "search_capabilities", "describe_capability",
                "invoke_capability"), visible);
    }

    @Test
    void 仅mcp_mock_scope_两mock写件可见() {
        Set<String> visible = names(List.of("mcp.mock"), false);
        assertEquals(Set.of("create_mock_stub", "publish_mock_space",
                "list_capabilities", "search_capabilities", "describe_capability",
                "invoke_capability"), visible);
    }

    @Test
    void discoveryFamilyNeedsAnMcpScopeButNoParticularOne() {
        for (List<String> scopes : List.of(List.of("mcp.case"), List.of("mcp.mock"),
                List.of("mcp.read"), List.of("mcp.exec"), List.of("mcp.doc"))) {
            assertTrue(names(scopes, false).containsAll(DISCOVERY_TOOLS),
                    "an agent holding " + scopes + " cannot ask what it may address");
        }
        assertTrue(names(List.of("project.read"), false).isEmpty(),
                "a token outside the mcp scope family must see nothing on this face");
        assertTrue(names(List.of(), false).isEmpty());
    }

    @Test
    void 只读开关true_写工具从列表消失非仅拒绝() {
        Set<String> visible = names(List.of("mcp.case", "mcp.mock", "mcp.read"), true);
        assertEquals(Set.of("list_requirements", "get_cases", "get_script", "get_exec_result",
                "list_mock_spaces", "inspect_mock_hits", "tokens.usage",
                "list_capabilities", "search_capabilities", "describe_capability",
                "invoke_capability"), visible);
        assertTrue(filter.visibleFor(List.of("mcp.case", "mcp.mock", "mcp.read"), true).stream()
                .noneMatch(McpToolDefinition::writeTool), "只读态列表仍有写工具=违反 TC-MCP-06");
    }

    @Test
    void 无相关scope_列表为空但类型合法() {
        assertTrue(names(List.of("project.read"), false).isEmpty());
        assertTrue(names(List.of(), false).isEmpty());
        // an unknown mcp.* literal still counts as an mcp scope, so it reaches discovery only
        assertEquals(DISCOVERY_TOOLS, names(List.of("mcp.other"), false));
    }

    @Test
    void 多scope并集去重_mock族随scope缺席不泄露() {
        List<String> dup = List.of("mcp.read", "mcp.read", "mcp.case");
        // case 3 + read 7 + the 4 widened discovery-family rows; the two mcp.mock tools stay
        // hidden because their scope is absent from the token
        assertEquals(14, names(dup, false).size());
    }

    @Test
    void wholeFaceWildcard_grantsEveryToolOnTheCatalog() {
        Set<String> every = McpToolSeedFixture.definitions().stream()
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertEquals(every, names(List.of("mcp.*"), false),
                "mcp.* must expand to the full tool face, not to nothing");
    }

    @Test
    void familyWildcard_grantsFamilyAndSubScopesButNoOtherFamily() {
        Set<String> reviewFamily = McpToolSeedFixture.definitions().stream()
                .filter(t -> t.requiredScope().equals("mcp.review")
                        || t.requiredScope().startsWith("mcp.review."))
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertFalse(reviewFamily.isEmpty(), "fixture must carry review-family tools for this to prove anything");
        Set<String> visible = names(List.of("mcp.review.*"), false);
        assertEquals(reviewFamily, visible.stream().filter(reviewFamily::contains).collect(Collectors.toSet()),
                "mcp.review.* must address every review-family tool including sub-scope rows");
        assertTrue(visible.containsAll(DISCOVERY_TOOLS),
                "a wildcard token still reaches the discovery family");
        Set<String> otherFamilies = McpToolSeedFixture.definitions().stream()
                .filter(t -> !t.requiredScope().equals("mcp.review")
                        && !t.requiredScope().startsWith("mcp.review.")
                        && !t.requiredScope().equals("mcp.discover"))
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertTrue(visible.stream().noneMatch(otherFamilies::contains),
                "mcp.review.* leaked tools outside its family");
    }

    private Set<String> namesWithAllowlist(List<String> scopes, boolean readonly, List<String> allowlist) {
        return filter.visibleFor(scopes, readonly, List.of(), allowlist).stream()
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
    }

    @Test
    void allowlistAbsent_keepsTheScopeExpandedFaceUntouched() {
        assertEquals(names(List.of("mcp.read"), false), namesWithAllowlist(List.of("mcp.read"), false, null),
                "a token without an allowlist (null) must keep the plain scope-expanded face");
    }

    @Test
    void allowlist_intersectsScopeExpansionByToolNameAndNeverWidens() {
        Set<String> visible = namesWithAllowlist(List.of("mcp.read"), false,
                List.of("list_requirements", "create_case"));
        assertEquals(Set.of("list_requirements"), visible,
                "create_case sits outside the mcp.read expansion, so an allowlist tick can never widen the pin");
    }

    @Test
    void allowlistEmpty_hidesEvenTheDiscoveryFamily() {
        assertTrue(namesWithAllowlist(List.of("mcp.*"), false, List.of()).isEmpty(),
                "an explicit empty allowlist is a full pin, not a missing pin");
    }

    @Test
    void allowlist_appliesToDynamicallySuppliedFamilyToo() {
        McpToolDefinition extra = new McpToolDefinition("api_extra_probe", "probe tool",
                false, "mcp.read", "{\"type\":\"object\"}");
        Set<String> visible = filter.visibleFor(List.of("mcp.read"), false, List.of(extra),
                        List.of("list_requirements", "api_extra_probe")).stream()
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertEquals(Set.of("list_requirements", "api_extra_probe"), visible,
                "one filter decides for both sources; a pass-through row outside the pin stays hidden");
    }

    @Test
    void exactScope_grantsOnlyItsOwnRow_notTheWholeFamily() {
        Set<String> visible = names(List.of("mcp.review"), false);
        Set<String> exactOnly = McpToolSeedFixture.definitions().stream()
                .filter(t -> t.requiredScope().equals("mcp.review"))
                .map(McpToolDefinition::name)
                .collect(Collectors.toSet());
        assertEquals(exactOnly, visible.stream().filter(name -> !DISCOVERY_TOOLS.contains(name))
                .collect(Collectors.toSet()),
                "an exact scope must not silently widen to family wildcards");
    }
}
