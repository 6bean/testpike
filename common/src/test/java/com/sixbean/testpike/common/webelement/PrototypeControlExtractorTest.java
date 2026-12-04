package com.sixbean.testpike.common.webelement;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the shared prototype-card control parser
 * single source, R40): the same folded patterns the stage-2 bridge used to
 * own, now card-scoped with per-line name/kind attribution so the element
 * ledger writer and the citation checker can never disagree on what a
 * prototype control is.
 */
class PrototypeControlExtractorTest {

    @Test
    void labelledLineCarriesIdentifierAndKind() {
        List<PrototypeControl> out =
                PrototypeControlExtractor.extract("字段：loginUsername（必填）");
        assertEquals(1, out.size());
        assertEquals("loginUsername", out.get(0).identifier());
        assertEquals("字段", out.get(0).kind());
    }

    @Test
    void parenthesisedLineCarriesDisplayNameBeforeTheId() {
        List<PrototypeControl> out =
                PrototypeControlExtractor.extract("- 用户名输入框（loginName_01）");
        assertEquals(1, out.size());
        assertEquals("loginName_01", out.get(0).identifier());
        assertEquals("用户名输入框", out.get(0).displayName());
    }

    @Test
    void camelTokenStandingAloneStillCountsAsAnIdentifier() {
        List<PrototypeControl> out = PrototypeControlExtractor.extract("页面里有 gldField03Zq 一个输入域");
        assertEquals(1, out.size());
        assertEquals("gldField03Zq", out.get(0).identifier());
        assertNull(out.get(0).displayName());
    }

    @Test
    void genericActionWordsAreNeverIdentifiers() {
        // Every action script carries these; counting them would let any
        // draft fake a citation and silence the checker.
        assertTrue(PrototypeControlExtractor.extract("input css xpath description target")
                .isEmpty());
    }

    @Test
    void identifiersAreDistinctInFirstSeenOrderAcrossPatternPasses() {
        String card = "字段：alphaField（必填）\n按钮：betaButton\ngammaBox 是容器";
        assertEquals(List.of("alphaField", "betaButton", "gammaBox"),
                PrototypeControlExtractor.identifiers(card));
    }

    @Test
    void repeatedIdentifierAppearsOnce() {
        String card = "字段：loginUsername\n提示：loginUsername 不能为空";
        assertEquals(List.of("loginUsername"), PrototypeControlExtractor.identifiers(card));
    }

    @Test
    void nullAndBlankInputYieldNothing() {
        assertTrue(PrototypeControlExtractor.extract(null).isEmpty());
        assertTrue(PrototypeControlExtractor.extract("   ").isEmpty());
        assertTrue(PrototypeControlExtractor.identifiers(null).isEmpty());
    }

    @Test
    void tooShortTokensAreIgnored() {
        // Same floor as the bridge patterns: identifier = letter + 2 more.
        assertTrue(PrototypeControlExtractor.identifiers("ab a1 xY9").isEmpty());
    }
}
