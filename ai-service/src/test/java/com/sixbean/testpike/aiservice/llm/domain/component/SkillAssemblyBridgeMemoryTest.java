package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.aichat.domain.component.AiCtxConfigResolver;
import com.sixbean.testpike.aiservice.aichat.domain.component.AiCtxProperties;
import com.sixbean.testpike.aiservice.aictx.domain.component.CtxMemoryHitWriter;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.SkillAssemblyRemoteItem;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Bridge-side memory injection wiring : the cap
 * {@code ai.ctx.memory-max-items} (K8 hot read via AiCtxConfigResolver) trims
 * memory items newest-first BEFORE assembly — the whole table never rides into
 * the system prompt, and no second injection chain exists (SKILL channel reused).
 * Injected ids reach the hit writer asynchronously through the recorder's
 * bounded queue (observation plane never blocks generation). Cold start with no
 * rows returns the empty segment unchanged (absence is reported as empty, never as an error).
 */
class SkillAssemblyBridgeMemoryTest {

    private static final long PROJECT_ID = 3L;

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final CtxMemoryHitWriter hitWriter = mock(CtxMemoryHitWriter.class);
    private final SkillUsageRecorder recorder = new SkillUsageRecorder(gateway, hitWriter);
    private final SkillAssemblyBridge bridge = new SkillAssemblyBridge(gateway,
            new LlmPromptAssembler(new TokenCounter()), recorder,
            new AiCtxConfigResolver(gateway, new AiCtxProperties()));

    private static SkillAssemblyRemoteItem memory(long id, String body) {
        return new SkillAssemblyRemoteItem(id, "project memory", 3, 0, 1, 0, body, 1);
    }

    private static SkillAssemblyRemoteItem skill(long id, String body) {
        return new SkillAssemblyRemoteItem(id, "SKILL-" + id, 3, 5, 1, 2, body, 0);
    }

    @Test
    void memoryIsTrimmedToCapNewestFirstAndHitsAreRecordedAsync() {
        when(gateway.getSysConfig(anyString())).thenReturn(null);
        when(gateway.getSysConfig("ai.doc.token-budget")).thenReturn("4000");
        when(gateway.getSysConfig(AiCtxConfigResolver.KEY_MEMORY_MAX_ITEMS)).thenReturn("2");
        when(gateway.getProjectAssembly(PROJECT_ID)).thenReturn(List.of(
                skill(9L, "API assertions must be explicit"),
                memory(21, "memory one"), memory(22, "memory two"),
                memory(23, "memory three"), memory(24, "memory four")));

        String segment = bridge.assemblySegment(SkillStage.CASE_GEN, PROJECT_ID, 42L, null);

        assertTrue(segment.contains("API assertions must be explicit"), "SKILL channel stays intact");
        assertTrue(segment.contains("memory four"), "newest memory missing: " + segment);
        assertTrue(segment.contains("memory three"));
        assertFalse(segment.contains("memory two"), "memories beyond cap 2 must be trimmed");
        assertFalse(segment.contains("memory one"));

        ArgumentCaptor<List<Long>> captor = ArgumentCaptor.forClass(List.class);
        verify(hitWriter, timeout(2000)).recordHits(captor.capture());
        assertEquals(List.of(24L, 23L), captor.getValue(), "hits are exactly the two newest injected rows");
    }

    @Test
    void coldStartWithoutRowsReturnsEmptySegmentAndZeroHits() {
        when(gateway.getSysConfig(anyString())).thenReturn(null);
        when(gateway.getProjectAssembly(PROJECT_ID)).thenReturn(List.of());

        assertEquals("", bridge.assemblySegment(SkillStage.CASE_GEN, PROJECT_ID, 9L, null));
        verifyNoInteractions(hitWriter);
    }
}
