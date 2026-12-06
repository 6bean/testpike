package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineWatchView;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.llmconfig.domain.component.GoldenReplayTargets;
import com.sixbean.testpike.core.llmconfig.domain.component.RouteReplayTarget;
import com.sixbean.testpike.core.llmconfig.infrastructure.remote.client.GoldenReplayRouteClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Auto-replay dispatch for the golden pipeline axis: whenever the replay-input
 * fingerprint moved past the watermark on the newest pipeline verdict, the
 * scheduler owes one machine-initiated replay instead of waiting for a human
 * to remember to ask.
 *
 * <p>Covers: disabled switch dispatches nowhere; a matched watermark dispatches
 * nowhere; a stale watermark dispatches exactly once per target with the
 * registry domain/family and the configured project; a repeated scan inside
 * the cooldown window with the same fingerprint stays silent (a running replay
 * is not re-billed while it lands); a fingerprint change mid-cooldown demands
 * a fresh dispatch immediately; one failing leg never stops the fan-out nor
 * throws back to the scheduler thread. Every collaborator here is a seam
 * stub (L2 boundary isolation — the live leg rides the later L3 window).
 */
class GoldenPipelineReplaySchedulerTest {

    private ConfigService configService;
    private GoldenReplayTargets targets;
    private final AtomicBoolean needsReplay = new AtomicBoolean(true);
    private final AtomicReference<String> fingerprint = new AtomicReference<>("fp-1");
    private GoldenReplayRouteClient routeClient;
    private GoldenPipelineReplayScheduler scheduler;

    @BeforeEach
    void setUp() throws Exception {
        configService = mock(ConfigService.class);
        targets = mock(GoldenReplayTargets.class);
        routeClient = mock(GoldenReplayRouteClient.class);
        GoldenPipelineChangeWatch watch = mock(GoldenPipelineChangeWatch.class);
        when(watch.watch(anyLong(), anyString(), anyString()))
                .thenAnswer(invocation -> new GoldenPipelineWatchView(
                        invocation.getArgument(1), invocation.getArgument(2),
                        fingerprint.get(), "stale", needsReplay.get()));
        stubConfig("1", "60", "7");
        when(targets.registeredTargets()).thenReturn(List.of(
                new RouteReplayTarget("doc", "extract-system"),
                new RouteReplayTarget("case", "gen-plan")));
        scheduler = new GoldenPipelineReplayScheduler(configService, targets, watch, routeClient,
                org.mockito.Mockito.mock(com.sixbean.testpike.core.sched.domain.component.JobRunner.class));
    }

    private void stubConfig(String enabled, String cooldownMinutes, String projectId) {
        when(configService.getValue(eq(GoldenPipelineReplayScheduler.KEY_ENABLED), anyString()))
                .thenReturn(enabled);
        when(configService.getValue(eq(GoldenPipelineReplayScheduler.KEY_COOLDOWN), anyString()))
                .thenReturn(cooldownMinutes);
        when(configService.getValue(eq(GoldenPipelineReplayScheduler.KEY_PROJECT), anyString()))
                .thenReturn(projectId);
    }

    @Test
    void disabledSwitchDispatchesNowhere() {
        stubConfig("0", "60", "7");
        scheduler.scanAndDispatch();
        verify(routeClient, never()).runPipelineReplay(anyString(), anyString(), anyLong());
    }

    @Test
    void matchedWatermarkDispatchesNowhere() {
        needsReplay.set(false);
        scheduler.scanAndDispatch();
        verify(routeClient, never()).runPipelineReplay(anyString(), anyString(), anyLong());
    }

    @Test
    void staleWatermarkDispatchesEachRegisteredTargetOnce() {
        scheduler.scanAndDispatch();
        verify(routeClient, times(1)).runPipelineReplay("doc", "extract-system", 7L);
        verify(routeClient, times(1)).runPipelineReplay("case", "gen-plan", 7L);
    }

    @Test
    void sameFingerprintInsideCooldownIsNotReDispatched() {
        scheduler.scanAndDispatch();
        scheduler.scanAndDispatch();
        verify(routeClient, times(1)).runPipelineReplay(eq("doc"), eq("extract-system"), anyLong());
        verify(routeClient, times(1)).runPipelineReplay(eq("case"), eq("gen-plan"), anyLong());
    }

    @Test
    void fingerprintChangeInsideCooldownDemandsAFreshDispatch() {
        scheduler.scanAndDispatch();
        fingerprint.set("fp-2");
        scheduler.scanAndDispatch();
        verify(routeClient, times(2)).runPipelineReplay(eq("doc"), eq("extract-system"), anyLong());
    }

    @Test
    void oneFailingLegDoesNotStopTheFanOutNorThrow() {
        doThrow(new IllegalStateException("ai-service leg down"))
                .when(routeClient).runPipelineReplay(eq("doc"), anyString(), anyLong());
        assertDoesNotThrow(() -> scheduler.scanAndDispatch());
        verify(routeClient, times(1)).runPipelineReplay(eq("case"), eq("gen-plan"), anyLong());
    }

    @Test
    void unreadableRegistryEndsTheScanSilentlyWithoutDispatch() throws Exception {
        when(targets.registeredTargets()).thenThrow(new IllegalStateException("registry row malformed"));
        assertDoesNotThrow(() -> scheduler.scanAndDispatch());
        verify(routeClient, never()).runPipelineReplay(anyString(), anyString(), anyLong());
    }

    @Test
    void dispatchCarriesTheConfiguredProjectScope() {
        stubConfig("1", "30", "42");
        scheduler.scanAndDispatch();
        ArgumentCaptor<Long> projectCaptor = ArgumentCaptor.forClass(Long.class);
        verify(routeClient, times(2))
                .runPipelineReplay(anyString(), anyString(), projectCaptor.capture());
        assertEquals(List.of(42L, 42L), projectCaptor.getAllValues());
    }
}
