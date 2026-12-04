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
}
