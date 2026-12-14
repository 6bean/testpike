package com.sixbean.testpike.aiservice.gen.domain.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Key-set contract behind the template-variable guard: the readable key sets
 * must come from the same two places the executor resolves at run time —
 * the environment rows' {@code params} section and the project's data pool
 * item names. A readable set is the union over the project's environment rows
 * (generation is project-level, the target environment is not chosen yet);
 * an unreadable source answers "unknown" instead of an empty set, so the
 * caller can journal the outage instead of passing silently.
 */
class StepVariableKeySetsTest {

    @Test
    void readsParamKeysFromTheEnvironmentConfig() {
        String config = "{\"params\":{\"BASE_URL\":\"https://a\",\"ROLE_PAGE_ONLY\":\"x\"},"
                + "\"baseUrl\":\"https://a\"}";

        assertEquals(Set.of("BASE_URL", "ROLE_PAGE_ONLY"), StepVariableKeySets.envKeysOf(config));
    }

    @Test
    void blankConfigYieldsNoKeys() {
        assertTrue(StepVariableKeySets.envKeysOf(null).isEmpty());
        assertTrue(StepVariableKeySets.envKeysOf("  ").isEmpty());
    }

    @Test
    void malformedConfigYieldsNoKeysInsteadOfThrowing() {
        assertTrue(StepVariableKeySets.envKeysOf("{not json").isEmpty());
    }

    @Test
    void nonObjectParamsSectionYieldsNoKeys() {
        assertTrue(StepVariableKeySets.envKeysOf("{\"params\":\"legacy\"}").isEmpty());
    }

    @Test
    void unionKeepsKeysOfEveryEnvironmentRow() {
        List<String> configs = List.of(
                "{\"params\":{\"BASE_URL\":\"a\"}}",
                "{\"params\":{\"TOKEN\":\"b\"}}");

        assertEquals(Set.of("BASE_URL", "TOKEN"), StepVariableKeySets.envKeysOfAll(configs));
    }

    @Test
    void unknownSourceIsReportedAsUnknownNotAsEmpty() {
        assertFalse(StepVariableKeySets.known(null), "an unreadable source must not read as an empty key set");
        assertTrue(StepVariableKeySets.known(new StepVariableKeySets.KeySets(Set.of(), Set.of())));
    }

    /**
     * Empty key surface must not lock the model onto a reference set that has
     * no members (the dead end a live batch hit: every revision round kept
     * the literal because "only reference the listed keys: (none)" is
     * unsatisfiable by construction). The guide instead names the honest
     * manual-refinement channel and the two entries where keys get created.
     */
    @Test
    void emptyKeySurfaceRoutesRepairToHonestMarkAndConfigEntries() {
        String guide = StepVariableKeySets.keySurfaceGuide(
                new StepVariableKeySets.KeySets(Set.of(), Set.of()));

        assertTrue(guide.contains("需人工精化"), "empty surface must route the repair to the honest-mark channel"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertTrue(guide.contains("环境配置"), "empty surface must name the env key config entry"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertTrue(guide.contains("数据池"), "empty surface must name the data pool entry"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertFalse(guide.contains("只能引用下列键名"), "an empty surface must not lock a non-existent reference set"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertFalse(guide.contains("（未配置）"), "the dead-end empty marker must be gone"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
    }

    @Test
    void nonEmptyKeySurfaceStillLocksTheReferenceSet() {
        String guide = StepVariableKeySets.keySurfaceGuide(
                new StepVariableKeySets.KeySets(Set.of("BASE", "LOGIN_PWD"), Set.of("login_user")));

        assertTrue(guide.contains("只能引用下列键名")); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertTrue(guide.contains("BASE") && guide.contains("LOGIN_PWD") && guide.contains("login_user"));
        assertFalse(guide.contains("（未配置）")); // no-cjk-keep: zh assertion over the LLM guide line (business data)
    }

    @Test
    void oneSideEmptyForbidsThatSidePlaceholderInsteadOfListingNone() {
        String guide = StepVariableKeySets.keySurfaceGuide(
                new StepVariableKeySets.KeySets(Set.of("BASE"), Set.of()));

        assertTrue(guide.contains("只能引用下列键名"), "the readable side stays a locked reference set"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertTrue(guide.contains("BASE"));
        assertTrue(guide.contains("禁引用 {{DATA:键名}}"), "the empty side must forbid its placeholder shape"); // no-cjk-keep: zh assertion over the LLM guide line (business data)
        assertFalse(guide.contains("（未配置）")); // no-cjk-keep: zh assertion over the LLM guide line (business data)
    }
}
