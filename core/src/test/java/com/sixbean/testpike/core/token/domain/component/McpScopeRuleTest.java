package com.sixbean.testpike.core.token.domain.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Token scope vocabulary contract: an exact literal must be a registered scope, a wildcard may
 * only cover a family that actually exists, and both faces of the grammar (creation-time reject
 * and registry-row accept) read the same single source.
 */
class McpScopeRuleTest {

    @Test
    void registeredExactScopesAndCiAreTokenLegal() {
        for (String good : new String[] {"mcp.read", "mcp.case", "mcp.mock", "mcp.doc",
                "mcp.gen", "mcp.script", "mcp.review", "mcp.review.confirm", "mcp.exec",
                "mcp.discover", "ci"}) {
            assertTrue(McpScopeRule.isTokenScopeLegal(good), good + " is a served scope, must stay legal");
        }
    }

    @Test
    void wildcardsOverRealFamiliesAreTokenLegal() {
        assertTrue(McpScopeRule.isTokenScopeLegal("mcp.*"),
                "mcp.* grants the whole MCP face and must be storable");
        assertTrue(McpScopeRule.isTokenScopeLegal("mcp.review.*"),
                "the review family carries sub-scope rows, its family wildcard must be storable");
        assertTrue(McpScopeRule.isTokenScopeLegal("mcp.case.*"));
    }

    @Test
    void unknownNamesAndMalformedWildcardsAreRejected() {
        for (String bad : new String[] {"mcp.nope", "mcp.nope.*", "mcp.", "mcp", "*", "",
                "Ci", "ci.", "ftp.write", "mcp.review.confirm.deep"}) {
            assertFalse(McpScopeRule.isTokenScopeLegal(bad),
                    bad + " addresses no capability on any face, the token value domain must reject it");
        }
    }

    @Test
    void legalScopeTextNamesEveryExactValue() {
        String text = McpScopeRule.legalScopeCatalogText();
        assertTrue(text.contains("mcp.review.confirm"), "sub-scope rows must appear in the reject guidance");
        assertTrue(text.contains("ci"), "the CI sibling must appear in the reject guidance");
    }
}
