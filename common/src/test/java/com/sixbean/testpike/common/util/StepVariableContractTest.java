package com.sixbean.testpike.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Contract for the template-variable fake-path guard: steps may only reference
 * environment keys that exist on the project's environment rows and data keys
 * that exist in the project's data pool; anything else has to be rejected with
 * the variable named, the entry where it is defined and the verb that adds it.
 */
class StepVariableContractTest {

    private static final Set<String> ENV_KEYS = Set.of("BASE_URL", "ROLE_PAGE_ONLY");
    private static final Set<String> DATA_KEYS = Set.of("BRAND_ID_OTHER", "BRAND_NAME");

    /**
     * The authorised refinement marker is a legal unresolved state at the save
     * door (the project carries no resolvable key to name) and the single
     * detection source the dispatch gate reads. Unknown dialect prefixes stay
     * fabricated: one judgement piece, no second exemption.
     */
    @Test
    void refinementMarkerSavesLegallyButStaysDetectableAsUnresolved() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "type {{REFINE:test account password}} into the password box", ENV_KEYS, DATA_KEYS);
        assertTrue(violations.isEmpty(),
                "the authorised refinement marker is legal to save: " + violations);

        assertTrue(StepVariableContract.hasRefinement("type {{REFINE:test account password}}"),
                "the marker must be detected through this single source");
        assertEquals(2, StepVariableContract.refinementCount("a {{REFINE:x1}} b {{REFINE:x2}} c"),
                "the count feeds the dispatch refusal sentence");
        assertFalse(StepVariableContract.hasRefinement("normal step {{ENV:BASE_URL}}"),
                "a resolvable placeholder is not a refinement marker");
        assertFalse(StepVariableContract.hasRefinement("plain text without markers"),
                "plain text carries no marker");

        List<StepVariableContract.Violation> fabricated = StepVariableContract.validate(
                "{{LOCATOR:login_btn}}", ENV_KEYS, DATA_KEYS);
        assertFalse(fabricated.isEmpty(),
                "non-REFINE unknown prefixes stay rejected (no relaxation of the fabricated family)");
        assertEquals(StepVariableContract.Kind.FABRICATED, fabricated.get(0).kind());
    }

    @Test
    void extractsEnvironmentAndDataReferencesInOrderWithoutDuplicates() {
        List<StepVariableContract.Ref> refs = StepVariableContract.refsOf(
                "打开 {{ENV:BASE_URL}}/login，用 {{DATA:BRAND_ID_OTHER}} 搜索，"
                        + "再次回到 {{ENV:BASE_URL}}");

        assertEquals(2, refs.size());
        assertEquals(StepVariableContract.Kind.ENV, refs.get(0).kind());
        assertEquals("BASE_URL", refs.get(0).key());
        assertEquals(StepVariableContract.Kind.DATA, refs.get(1).kind());
        assertEquals("BRAND_ID_OTHER", refs.get(1).key());
    }

    @Test
    void definedKeysPassValidation() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "打开 {{ENV:BASE_URL}}/login，选择 {{DATA:BRAND_ID_OTHER}}", ENV_KEYS, DATA_KEYS);

        assertTrue(violations.isEmpty(), () -> "unexpected violations: " + violations);
    }

    @Test
    void undefinedEnvironmentKeyIsRejectedWithTheKeyAndWhereToDefineIt() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "以 {{ENV:USER_WITHOUT_PAGE_PERM}} 登录", ENV_KEYS, DATA_KEYS);

        assertEquals(1, violations.size());
        StepVariableContract.Violation violation = violations.get(0);
        assertEquals(StepVariableContract.Kind.ENV, violation.kind());
        assertEquals("USER_WITHOUT_PAGE_PERM", violation.key());
        assertTrue(violation.guidance().contains("{{ENV:USER_WITHOUT_PAGE_PERM}}"),
                "guidance must name the exact token the step carries");
        assertTrue(violation.guidance().contains("环境配置"),
                "guidance must point at the entry that defines environment keys");
        assertTrue(violation.guidance().contains("变量"),
                "guidance must name the field that adds the key");
    }

    @Test
    void undefinedDataKeyIsRejectedAndPointsAtTheDataPool() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "输入 {{DATA:BRAND_CODE_UNCONFIGURED_PERM}} 后保存", ENV_KEYS, DATA_KEYS);

        assertEquals(1, violations.size());
        assertEquals(StepVariableContract.Kind.DATA, violations.get(0).kind());
        assertTrue(violations.get(0).guidance().contains("造数"),
                "guidance must point at the data pool entry");
    }

    @Test
    void selfInventedSelectorPrefixesAreFabricatedAndAskForSurveying() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "点击 {{LOCATOR:brandEditButton}}，再点击 {{UI:saveBtn}}", ENV_KEYS, DATA_KEYS);

        assertEquals(2, violations.size());
        assertEquals(StepVariableContract.Kind.FABRICATED, violations.get(0).kind());
        assertTrue(violations.get(0).guidance().contains("测绘"),
                "fabricated selector variables must ask for a survey instead of another invented name");
    }

    @Test
    void platformResolvedPrefixesStayAccepted() {
        assertTrue(StepVariableContract.validate(
                "脚本引用 {{VAR:orderNo}} 与 {{CRED:erp}}", ENV_KEYS, DATA_KEYS).isEmpty());
    }

    @Test
    void environmentKeyLookupIsExactSoCaseDriftIsCaught() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "打开 {{ENV:base_url}}", ENV_KEYS, DATA_KEYS);

        assertEquals(1, violations.size(), "a lowercase spelling is not the registered BASE_URL key");
        assertEquals("base_url", violations.get(0).key());
    }

    @Test
    void refusalMessageCarriesCountTokensAndEntryInOneSentence() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "打开 {{ENV:MISSING_ONE}}，输入 {{DATA:MISSING_TWO}}", ENV_KEYS, DATA_KEYS);

        String refusal = StepVariableContract.refusalMessage(violations);

        assertTrue(refusal.contains("2"), "refusal must state how many references are undefined");
        assertTrue(refusal.contains("{{ENV:MISSING_ONE}}"));
        assertTrue(refusal.contains("{{DATA:MISSING_TWO}}"));
        assertFalse(refusal.isBlank());
    }

    @Test
    void cleanTextProducesNoReferences() {
        assertTrue(StepVariableContract.refsOf("点击保存按钮并断言提示成功").isEmpty());
    }

    @Test
    void malformedCjkDataKeyIsRejectedAsUnbuildableAndNeverPointsAtThePoolEntry() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "输入 {{DATA:登录账号}} 后点击", ENV_KEYS, DATA_KEYS); // no-cjk-keep: the rejected key shape is the behaviour under test

        assertEquals(1, violations.size());
        StepVariableContract.Violation violation = violations.get(0);
        assertEquals(StepVariableContract.Kind.MALFORMED_KEY, violation.kind());
        assertTrue(violation.guidance().contains("{{DATA:登录账号}}"), // no-cjk-keep: the guidance must echo the exact rejected token
                "guidance must name the exact token the step carries");
        assertFalse(violation.guidance().contains("新增键 登录账号"), // no-cjk-keep: this dead entry is exactly the fake path this guard forbids
                "guidance must not send the user to create a key the pool guard rejects by name shape");
        assertTrue(violation.guidance().contains("合法键名"), // no-cjk-keep: operator-facing repair verb
                "guidance must name the executable repair");
    }

    @Test
    void identifierShapedKeysKeepTheirExistingKinds() {
        StepVariableContract.Ref ascii = StepVariableContract.refsOf("{{DATA:login_account}}").get(0);
        assertEquals(StepVariableContract.Kind.DATA, ascii.kind());
        assertTrue(StepVariableContract.validate("{{DATA:login_account}}", ENV_KEYS, DATA_KEYS)
                .get(0).guidance().contains("造数"), // no-cjk-keep: entry word asserted to stay pool-facing for buildable keys
                "a buildable-but-undefined key still points at the data pool entry");
    }

    @Test
    void refusalMessageCarriesTheFullTokenOfAMalformedKey() {
        List<StepVariableContract.Violation> violations = StepVariableContract.validate(
                "打开 {{ENV:登录页地址}}", ENV_KEYS, DATA_KEYS); // no-cjk-keep: malformed ENV key is the behaviour under test

        assertEquals(1, violations.size());
        assertTrue(StepVariableContract.refusalMessage(violations).contains("{{ENV:登录页地址}}"), // no-cjk-keep: the token under test
                "the refusal summary must show the malformed token verbatim");
    }

    @Test
    void refinementTokenHelperAcceptsOnlyTheAuthorisedShape() {
        // The save-gate whitelist delegates through this helper: the marker with a
        // purpose is true, every look-alike stays false so the delegation cannot
        // widen the grammar (one detection source, R40).
        assertTrue(StepVariableContract.isRefinementToken("REFINE:login account name"));
        assertTrue(StepVariableContract.isRefinementToken("REFINE:账号A用户名")); // no-cjk-keep: purpose text is free-form by contract
        assertFalse(StepVariableContract.isRefinementToken("REFINE"));
        assertFalse(StepVariableContract.isRefinementToken("REFINE:"));
        assertFalse(StepVariableContract.isRefinementToken("REFINED:acct"));
        assertFalse(StepVariableContract.isRefinementToken("refine:acct"));
        assertFalse(StepVariableContract.isRefinementToken("ENV:REFINE_LIKE"));
        assertFalse(StepVariableContract.isRefinementToken(null));
    }
}
