package com.sixbean.testpike.aiservice.mock.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.ExhaustiveRecallDirectives;
import com.sixbean.testpike.aiservice.llm.pipeline.RecallDirectiveSwitch;
import com.sixbean.testpike.aiservice.llm.pipeline.RequirementGranularityContract;
import com.sixbean.testpike.aiservice.mock.infrastructure.remote.MockDraftArtifactGateway;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * contract for the exhaustive-recall face on the mock-draft generation side
 * after its governance key was retired: both queue consumers share
 * {@code buildSystemPrompt}, so proving the always-on door at that single
 * point covers the whole face. The prompt must carry the shared clause
 * block and the granularity paragraph from the single sources, and the face
 * must never read a governance value again; the job-type clause keeps its
 * own bytes.
 */
class MockDraftRecallDirectiveContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final MockDraftGenServiceImpl service = new MockDraftGenServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(MockDraftArtifactGateway.class), new ObjectMapper(), null);

    @Test
    void promptAlwaysCarriesTheSharedBlockBytesAndNeverReadsGovernance() {
        String prompt = service.buildSystemPrompt("edge-scenarios");

        for (String clause : ExhaustiveRecallDirectives.CLAUSES) {
            assertTrue(prompt.contains(clause), "四句字面逐枚入 prompt，缺: " + clause);
        }
        assertTrue(prompt.contains(ExhaustiveRecallDirectives.block()),
                "注入段字节必须等于公共件 block，禁另一份拼写");
        assertTrue(prompt.contains("应用点：edge-scenarios"), "the job-type clause must stay in place"); // no-cjk-keep: pins the pre-existing zh job-type segment bytes
        verify(coreGateway, never()).getSysConfig(anyString());
    }

    @Test
    void recallAndGranularityBlocksRideTheTailByteIdentically() {
        String prompt = service.buildSystemPrompt("spec-sync");

        String granularity = RecallDirectiveSwitch.granularitySegmentAlwaysOn(
                RequirementGranularityContract.Face.MOCK);
        assertFalse(granularity.isBlank(), "the granularity paragraph must be non-empty on the retired-key face");
        assertTrue(granularity.contains("【产出粒度】"), "the paragraph must come from the shared contract source: " + granularity); // no-cjk-keep: shared granularity block header literal
        String expectedTail = ExhaustiveRecallDirectives.block() + granularity;
        assertTrue(prompt.endsWith(expectedTail),
                "tail = recall block plus granularity paragraph from the shared sources: " + prompt);
        assertEquals(expectedTail,
                service.recallSegment() + service.granularitySegment(),
                "face segments are the shared door bytes, no second spelling");
    }
}
