package com.sixbean.testpike.core.mock.domain.component;

import static com.sixbean.testpike.core.support.RefusalGuidanceAssertions.assertThreeElements;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the R63 three-element contract for every refusal raised by the mock
 * save gate (space form + rule form) without booting infrastructure: the
 * offending value is echoed, the repair entry is quoted with its on-screen
 * label, an action word tells the user what to do next, and no sentence ends
 * in a dead end.
 *
 * <p>The quoted literals inside each refusal must match the shipped frontend
 * wording: the Mock Spaces page with its New Mock Space dialog, the Mock Docs
 * page with its structured rule form and row edit entry, and the Scenarios
 * page with its New Scenario dialog. Keep them in sync when the screens
 * change.
 */
class MockRuleRefusalsL2Test {

    @Test
    void spaceKeyIllegalEchoesValueAndQuotesTheField() {
        assertThreeElements(MockRuleRefusals.spaceKeyIllegal("Order Api"), "Order Api");
        assertTrue(MockRuleRefusals.spaceKeyIllegal("Order Api").getMessage().contains("New Mock Space"));
    }

    @Test
    void spaceAliasIllegalEchoesValueAndQuotesTheField() {
        assertThreeElements(MockRuleRefusals.spaceAliasIllegal("Bad Alias"), "Bad Alias");
    }

    @Test
    void rateLimitNotPositiveEchoesTheNumber() {
        assertThreeElements(MockRuleRefusals.rateLimitNotPositive(0), "0");
        assertTrue(MockRuleRefusals.rateLimitNotPositive(-3).getMessage().contains("-3"));
    }

    @Test
    void dailyQuotaNotPositiveEchoesTheNumber() {
        assertThreeElements(MockRuleRefusals.dailyQuotaNotPositive(0L), "0");
    }

    @Test
    void chaosOutOfRangeEchoesTheValueAndNamesTheRange() {
        assertThreeElements(MockRuleRefusals.chaosOutOfRange(130), "130", "0-100");
    }

    @Test
    void regexPathUncompilableEchoesPatternAndCompilerReason() {
        assertThreeElements(
                MockRuleRefusals.regexPathUncompilable("/orders/(?<id>", "Unclosed group"),
                "/orders/(?<id>", "Unclosed group");
    }

    @Test
    void templateBracesUnpairedEchoesPatternAndGivesTheLegalShape() {
        assertThreeElements(MockRuleRefusals.templateBracesUnpaired("/orders/{id"), "/orders/{id");
    }

    @Test
    void scenarioNameTooLongEchoesBothLengths() {
        assertThreeElements(MockRuleRefusals.scenarioNameTooLong(92), "92", "80");
    }

    @Test
    void matchersMustBeArrayQuotesTheCardLabel() {
        assertThreeElements(MockRuleRefusals.matchersMustBeArray("{\"op\":\"equals\"}"),
                "{\"op\":\"equals\"}");
    }

    @Test
    void responseMustBeObjectQuotesTheCardLabel() {
        assertThreeElements(MockRuleRefusals.responseMustBeObject("[200]"), "[200]");
    }

    @Test
    void jsonMalformedEchoesPayloadAndParserReason() {
        assertThreeElements(
                MockRuleRefusals.jsonMalformed("\"Matchers\"", "[{\"op\":", "Unexpected end-of-input"),
                "[{\"op\":", "Unexpected end-of-input");
    }

    @Test
    void blankRequiredQuotesTheFieldAndNamesTheEntry() {
        ServiceException refusal = MockRuleRefusals.blankRequired(
                MockRuleRefusals.SPACE_NAME_FIELD, MockRuleRefusals.SPACE_ENTRY_KEY);
        assertThreeElements(refusal, "Space name");
        assertEquals("mock.field.blank_required", refusal.getMessageKey());
        assertEquals(MockRuleRefusals.SPACE_NAME_FIELD, labelKey(refusal.getParams()[0]));
        assertEquals(MockRuleRefusals.SPACE_ENTRY_KEY, labelKey(refusal.getParams()[1]));
    }

    @Test
    void tooLongEchoesActualAndLimit() {
        ServiceException refusal = MockRuleRefusals.tooLong(MockRuleRefusals.RULE_NAME_FIELD, 120, 141);
        assertThreeElements(refusal, "141", "120");
        assertEquals("mock.field.too_long", refusal.getMessageKey());
        assertEquals(MockRuleRefusals.RULE_NAME_FIELD, labelKey(refusal.getParams()[0]));
        assertEquals(120, refusal.getParams()[1]);
        assertEquals(141, refusal.getParams()[2]);
    }

    @Test
    void valueNotAllowedEchoesValueAndTheAllowedSpectrum() {
        ServiceException refusal = MockRuleRefusals.valueNotAllowed(MockRuleRefusals.METHOD_FIELD,
                "TRACE", List.of("ANY", "GET", "POST"), MockRuleRefusals.RULE_ENTRY_KEY);
        assertThreeElements(refusal, "TRACE", "ANY", "POST");
        assertEquals("mock.field.value_not_allowed", refusal.getMessageKey());
        assertEquals("TRACE", refusal.getParams()[1]);
    }

    @SuppressWarnings("unchecked")
    private static String labelKey(Object param) {
        return ((java.util.Map<String, String>) param).get("key");
    }

    @Test
    void bindingSpaceMissingEchoesIdAndPointsAtTheSpacePage() {
        assertThreeElements(MockRuleRefusals.bindingSpaceMissing(417L), "417");
        assertTrue(MockRuleRefusals.bindingSpaceMissing(417L).getMessage().contains("Mock Spaces"));
    }

    @Test
    void bindingSpaceOtherProjectNamesTheOwnershipEdge() {
        assertThreeElements(MockRuleRefusals.bindingSpaceOtherProject(417L), "417");
        assertTrue(MockRuleRefusals.bindingSpaceOtherProject(417L).getMessage()
                .contains("belongs to another project"));
    }

    @Test
    void bindingSpaceDraftTeachesThePublishEntry() {
        assertThreeElements(MockRuleRefusals.bindingSpaceDraft(417L), "417", "Publish space");
    }

    @Test
    void bindingSpaceRetiredOffersRebindOrCopy() {
        assertThreeElements(MockRuleRefusals.bindingSpaceRetired(417L), "417", "Mock Spaces");
        assertTrue(MockRuleRefusals.bindingSpaceRetired(417L).getMessage().contains("Retired"));
    }

    @Test
    void stubVersionStaleEchoesExpectedVersionAndRefreshEntry() {
        assertThreeElements(MockRuleRefusals.stubVersionStale(7L, 3, BizErrorCode.VALIDATION_ERROR), "7", "3");
        assertTrue(MockRuleRefusals.stubVersionStale(7L, 3, BizErrorCode.VALIDATION_ERROR).getMessage().contains("Mock Docs"));
    }

    @Test
    void stubMissingEchoesRuleIdAndListEntry() {
        assertThreeElements(MockRuleRefusals.stubMissing(7L), "7");
        assertTrue(MockRuleRefusals.stubMissing(7L).getMessage().contains("Mock Docs"));
    }

    @Test
    void stateColumnsWithoutScenarioQuoteBothFields() {
        assertThreeElements(MockRuleRefusals.stateColumnsWithoutScenario(),
                "enter state", "advance state");
        assertTrue(MockRuleRefusals.stateColumnsWithoutScenario().getMessage().contains("scenario name"));
    }

    @Test
    void stubSpaceMissingEchoesSpaceIdAndCreateEntry() {
        assertThreeElements(MockRuleRefusals.stubSpaceMissing(417L), "417");
        assertTrue(MockRuleRefusals.stubSpaceMissing(417L).getMessage().contains("New Mock Space"));
    }

    @Test
    void scenarioGhostEchoesScenarioNameAndQuotesBothEntries() {
        assertThreeElements(MockRuleRefusals.scenarioGhost("order lifecycle"),
                "order lifecycle", "scenario name");
    }

    @Test
    void noRefusalSentenceEverEndsInADeadEnd() {
        List<String> all = List.of(
                MockRuleRefusals.spaceKeyIllegal("x").getMessage(),
                MockRuleRefusals.spaceAliasIllegal("x").getMessage(),
                MockRuleRefusals.rateLimitNotPositive(0).getMessage(),
                MockRuleRefusals.dailyQuotaNotPositive(0L).getMessage(),
                MockRuleRefusals.chaosOutOfRange(130).getMessage(),
                MockRuleRefusals.regexPathUncompilable("x", "boom").getMessage(),
                MockRuleRefusals.templateBracesUnpaired("x").getMessage(),
                MockRuleRefusals.scenarioNameTooLong(92).getMessage(),
                MockRuleRefusals.matchersMustBeArray("{}").getMessage(),
                MockRuleRefusals.responseMustBeObject("[]").getMessage(),
                MockRuleRefusals.jsonMalformed("\"Response\"", "{", "boom").getMessage(),
                MockRuleRefusals.blankRequired(MockRuleRefusals.SCENARIO_NAME_FIELD,
                        MockRuleRefusals.SCENARIO_ENTRY_KEY).getMessage(),
                MockRuleRefusals.tooLong(MockRuleRefusals.PATH_FIELD, 300, 301).getMessage(),
                MockRuleRefusals.valueNotAllowed(MockRuleRefusals.AUTH_MODE_FIELD, "jwt",
                        List.of("none"), MockRuleRefusals.SPACE_ENTRY_KEY).getMessage(),
                MockRuleRefusals.bindingSpaceMissing(1L).getMessage(),
                MockRuleRefusals.bindingSpaceOtherProject(1L).getMessage(),
                MockRuleRefusals.bindingSpaceDraft(1L).getMessage(),
                MockRuleRefusals.bindingSpaceRetired(1L).getMessage(),
                MockRuleRefusals.stubVersionStale(1L, 1, BizErrorCode.VALIDATION_ERROR).getMessage(),
                MockRuleRefusals.stubMissing(1L).getMessage(),
                MockRuleRefusals.stateColumnsWithoutScenario().getMessage(),
                MockRuleRefusals.stubSpaceMissing(1L).getMessage(),
                MockRuleRefusals.scenarioGhost("x").getMessage());
        for (String sentence : all) {
            assertTrue(sentence.contains("\"") && (sentence.contains("again")
                    || sentence.contains("first") || sentence.contains("then")),
                    "every refusal must quote an entry and tell the next step: [" + sentence + "]");
        }
    }

    @Test
    void everyKeyedRefusalCarriesItsStableDictionaryKey() {
        assertEquals("mock.rule.space_key_illegal", MockRuleRefusals.spaceKeyIllegal("x").getMessageKey());
        assertEquals("mock.rule.space_alias_illegal", MockRuleRefusals.spaceAliasIllegal("x").getMessageKey());
        assertEquals("mock.rule.rate_limit_not_positive", MockRuleRefusals.rateLimitNotPositive(0).getMessageKey());
        assertEquals("mock.rule.daily_quota_not_positive", MockRuleRefusals.dailyQuotaNotPositive(0L).getMessageKey());
        assertEquals("mock.rule.chaos_out_of_range", MockRuleRefusals.chaosOutOfRange(130).getMessageKey());
        assertEquals("mock.rule.regex_uncompilable",
                MockRuleRefusals.regexPathUncompilable("x", "boom").getMessageKey());
        assertEquals("mock.rule.braces_unpaired", MockRuleRefusals.templateBracesUnpaired("x").getMessageKey());
        assertEquals("mock.rule.matchers_not_array", MockRuleRefusals.matchersMustBeArray("{}").getMessageKey());
        assertEquals("mock.rule.response_not_object", MockRuleRefusals.responseMustBeObject("[]").getMessageKey());
        assertEquals("mock.rule.json_malformed",
                MockRuleRefusals.jsonMalformed("\"Response\"", "{", "boom").getMessageKey());
        assertEquals("mock.scenario.name_too_long", MockRuleRefusals.scenarioNameTooLong(92).getMessageKey());
        assertEquals("mock.binding.space_missing", MockRuleRefusals.bindingSpaceMissing(1L).getMessageKey());
        assertEquals("mock.binding.space_other_project", MockRuleRefusals.bindingSpaceOtherProject(1L).getMessageKey());
        assertEquals("mock.binding.space_draft", MockRuleRefusals.bindingSpaceDraft(1L).getMessageKey());
        assertEquals("mock.binding.space_retired", MockRuleRefusals.bindingSpaceRetired(1L).getMessageKey());
        assertEquals("mock.stub.version_stale", MockRuleRefusals.stubVersionStale(1L, 2, BizErrorCode.VALIDATION_ERROR).getMessageKey());
        assertEquals("mock.stub.not_found", MockRuleRefusals.stubMissing(1L).getMessageKey());
        assertEquals("mock.stub.state_without_scenario", MockRuleRefusals.stateColumnsWithoutScenario().getMessageKey());
        assertEquals("mock.stub.space_missing", MockRuleRefusals.stubSpaceMissing(1L).getMessageKey());
        assertEquals("mock.scenario.ghost", MockRuleRefusals.scenarioGhost("x").getMessageKey());
        assertEquals("mock.stub.dedup_blocked", MockRuleRefusals.stubDedupBlocked(1L, "r", BizErrorCode.RESOURCE_CONFLICT).getMessageKey());
        assertEquals("mock.scenario.name_duplicate", MockRuleRefusals.scenarioNameDuplicate("n", BizErrorCode.RESOURCE_CONFLICT).getMessageKey());
        assertEquals("mock.scenario.not_found", MockRuleRefusals.scenarioMissing(1L).getMessageKey());
        assertEquals("mock.scenario.space_missing", MockRuleRefusals.scenarioSpaceMissing(1L).getMessageKey());
    }
}
