package com.sixbean.testpike.aiservice.judge.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.ExhaustiveRecallDirectives;
import com.sixbean.testpike.aiservice.llm.pipeline.RequirementGranularityContract;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * mechanical contract for the exhaustive-recall clauses: after the judge
 * governance key was retired (R87-B), each of the four sentences rides the
 * question-generation system head verbatim from the shared always-on doors
 * with zero governance reads, and the appended block stays byte-identical
 * to the shared single source (no second spelling per face).
 */
class EvalQuestionRecallDirectiveContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final EvalQuestionGenServiceImpl service = new EvalQuestionGenServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper(), null, null);

    @Test
    void headAlwaysCarriesTheSharedBlockBytesAndNeverReadsGovernance() {
        String head = service.behaviorDirectivesHead();

        for (String clause : ExhaustiveRecallDirectives.CLAUSES) {
            assertTrue(head.contains(clause), "each clause rides the head, missing: " + clause);
        }
        assertTrue(head.contains(ExhaustiveRecallDirectives.block()),
                "injected bytes must equal the shared block, no second spelling");
        assertTrue(head.contains(
                        RequirementGranularityContract.block(RequirementGranularityContract.Face.QUESTION)),
                "granularity bytes must equal the shared block (question face trims the five-way split)");
        verify(coreGateway, never()).getSysConfig(anyString());
    }

    @Test
    void faceSegmentsComeFromTheSharedAlwaysOnDoors() {
        assertEquals(ExhaustiveRecallDirectives.block()
                        + RequirementGranularityContract.block(
                                RequirementGranularityContract.Face.QUESTION),
                service.recallSegment() + service.granularitySegment(),
                "face segments are the shared door bytes, no second spelling");
        verify(coreGateway, never()).getSysConfig(anyString());
    }
}
