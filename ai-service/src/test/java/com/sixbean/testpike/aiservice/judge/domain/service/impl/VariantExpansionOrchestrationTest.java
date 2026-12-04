package com.sixbean.testpike.aiservice.judge.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.DeterministicVariantEngine;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.LlmVariantStrategyExecutor;
import com.sixbean.testpike.aiservice.judge.domain.component.variant.VariantStrategyCatalog;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L2 assembly face of the variant-expansion orchestration door: the submit
 * gate validates registered strategy codes before a batch is opened, source
 * rows already carrying generation lineage are never re-expanded (a variant
 * of a variant would orphan its parent under exact-batch rollback), the
 * finished batch is written through the core publish door as a union of the
 * preserved rows plus new ai-generated rows sharing one gen-batch id, the
 * per-batch ceiling is a hot key whose refusal names the key and the repair
 * entry, and any strategy failure closes the run with an error event instead
 * of publishing a half batch.
 *
 * <p>Only component wiring is exercised here; the real chain legs (provider
 * calls, core round trip, tail-window replay) are proven by the L3 live door.
 */
class VariantExpansionOrchestrationTest {

    private final VariantStrategyCatalog catalog = new VariantStrategyCatalog();
    private final DeterministicVariantEngine deterministic =
            new DeterministicVariantEngine(catalog);
    private final LlmVariantStrategyExecutor llmExecutor =
            mock(LlmVariantStrategyExecutor.class);
    private final JudgeCoreGateway core = mock(JudgeCoreGateway.class);
    private final CoreGateway genGateway = mock(CoreGateway.class);
    private final TaskProcessEventStore events = mock(TaskProcessEventStore.class);
    private final VariantExpansionServiceImpl service = new VariantExpansionServiceImpl(
            catalog, deterministic, llmExecutor, core, genGateway, events);

    private static final String SET = "login-threshold-set";

    private Map<String, Object> row(String input, String expected, String source,
                                    String genBatch) {
        return Map.of("input", input, "expected", expected,
                "referenceDocs", List.of(), "source", source, "sensitive", 0,
                "genBatch", genBatch == null ? "" : genBatch);
    }

    private void stubSetRows(Map<String, Object>... rows) {
        when(core.sampleRows(eq(SET), anyInt())).thenReturn(List.of(rows));
        when(core.evalsetVersions()).thenReturn(List.of(Map.of("setName", SET, "version", 3)));
    }

    private com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest evalset(
            List<String> strategies, int count) {
        return new com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest(
                7L, "evalset", SET, null, strategies, count, 42L);
    }

    @Test
    void unknownStrategyCodeIsRefusedBeforeAnyBatchOpens() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> service.submit(evalset(List.of("no-such-strategy"), 2)));
        assertTrue(failure.getMessage().contains("synonym-rewrite"),
                "refusal must list the registered codes so the caller can fix the value");
        assertTrue(failure.getMessage().contains("judge/variant-strategy-catalog.json"),
                "refusal must name the registry file where a new code is registered");
        verify(core, never()).publishSamples(anyString(), any(), any());
        verify(events, never()).record(anyString(), anyString(), anyString(),
                anyString(), anyString(), any());
    }

    @Test
    void lineageCarryingRowsAreNeverReexpanded() {
        stubSetRows(
                row("How many login attempts trigger the lock?", "5", "manual", ""),
                row("already a variant", "5", "ai-generated", "vb-oldbatch"));

        service.submit(evalset(List.of("case-variant"), 1));

        ArgumentCaptor<List<Map<String, Object>>> published = ArgumentCaptor.forClass(List.class);
        verify(core, timeout(TimeUnit.SECONDS.toMillis(5))).publishSamples(
                eq(SET), published.capture(), eq(42L));
        List<Map<String, Object>> rows = published.getValue();
        Map<String, Object> variant = rows.stream()
                .filter(r -> "ai-generated".equals(r.get("source"))
                        && String.valueOf(r.get("genBatch")).startsWith("vb-"))
                .filter(r -> !"already a variant".equals(r.get("input")))
                .findFirst().orElseThrow();
        assertEquals("vb-oldbatch", rows.stream()
                        .filter(r -> "already a variant".equals(r.get("input")))
                        .findFirst().orElseThrow().get("genBatch"),
                "the pre-existing lineage row must survive the union untouched");
        assertTrue(String.valueOf(variant.get("input")).toLowerCase()
                        .contains("login attempts"),
                "the variant rewrites casing only, entities stay intact");
        assertEquals("5", variant.get("expected"));
    }

    @Test
    void perBatchCeilingIsAHotKeyAndRefusalNamesTheRepairEntry() {
        stubSetRows(row("How many login attempts trigger the lock?", "5", "manual", ""));
        when(genGateway.getSysConfig(VariantExpansionServiceImpl.KEY_MAX_ROWS)).thenReturn("3");

        com.sixbean.testpike.common.exception.ServiceException failure = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> service.submit(evalset(List.of("case-variant"), 10)));
        assertTrue(failure.getMessage().contains(VariantExpansionServiceImpl.KEY_MAX_ROWS),
                "the refusal must name the config key literally");
        assertTrue(failure.getMessage().contains("System settings"),
                "the refusal must point at the operator repair entry");
        verify(core, never()).publishSamples(anyString(), any(), any());
    }

    @Test
    void strategyFailureClosesTheRunWithoutPublishingAHalfBatch() {
        stubSetRows(row("How many login attempts trigger the lock?", "5", "manual", ""),
                row("Does the lock reset after ten minutes?", "yes", "manual", ""));
        when(llmExecutor.expand(eq("synonym-rewrite"), anyString(), any(), anyLong(), anyLong()))
                .thenThrow(new com.sixbean.testpike.common.exception.ServiceException(
                        "off", 500));

        service.submit(evalset(List.of("synonym-rewrite"), 2));

        verify(events, timeout(TimeUnit.SECONDS.toMillis(5))).record(
                eq("variant-expand"), anyString(), anyString(), eq("error"),
                anyString(), any());
        verify(core, never()).publishSamples(anyString(), any(), any());
    }

    @Test
    void requirementSeedExpandsIntoTheTargetSetWithReviewableBlankExpected() {
        when(genGateway.getRequirement(eq(88L))).thenReturn(
                new CoreGateway.RequirementBrief(88L, "Accounts lock after failed logins",
                        "The account locks after 5 failed attempts", null));
        when(core.sampleRows(eq(SET), anyInt())).thenReturn(List.of());
        when(core.evalsetVersions()).thenReturn(List.of());

        service.submit(new com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest(
                7L, "requirement", SET, 88L, List.of("case-variant"), 1, 42L));

        ArgumentCaptor<List<Map<String, Object>>> published = ArgumentCaptor.forClass(List.class);
        verify(core, timeout(TimeUnit.SECONDS.toMillis(5))).publishSamples(
                eq(SET), published.capture(), eq(42L));
        Map<String, Object> variant = published.getValue().get(0);
        assertEquals("ai-generated", variant.get("source"));
        assertTrue(String.valueOf(variant.get("genBatch")).startsWith("vb-"));
    }
}
