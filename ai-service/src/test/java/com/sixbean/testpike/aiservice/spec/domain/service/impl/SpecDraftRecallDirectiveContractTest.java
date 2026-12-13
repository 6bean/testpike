package com.sixbean.testpike.aiservice.spec.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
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
 * Contract for the spec-contract extraction face after the R87-B retirement of
 * the two governance keys: the recall and granularity blocks are always-on
 * single-source bytes with no config access at all, so a retired face can
 * never silently lose its clause, and the assembly tail still carries exactly
 * one output-language clause on top of the conservative built-in contract.
 */
class SpecDraftRecallDirectiveContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final SpecDraftExtractServiceImpl service = new SpecDraftExtractServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper(), null);

    @Test
    void behaviorHeadAlwaysCarriesTheSharedBlocksAndNeverReadsGovernance() {
        String head = service.behaviorDirectivesHead();

        for (String clause : ExhaustiveRecallDirectives.CLAUSES) {
            assertTrue(head.contains(clause),
                    "every shared recall clause must ride the head, missing: " + clause);
        }
        assertTrue(head.contains(ExhaustiveRecallDirectives.block()),
                "injected bytes must equal the single-source block, no second spelling");
        assertTrue(head.contains(
                        RequirementGranularityContract.block(RequirementGranularityContract.Face.CONTRACT)),
                "granularity paragraph bytes must equal the single-source block of the contract face");
        assertTrue(head.contains(BehaviorKernelAssembly.KERNEL_CLAUSE),
                "kernel invariant clause stays exactly once even without any governance row");
        String tail = com.sixbean.testpike.aiservice.aichat.domain.component
                .ChatBehaviorDirectives.outputLanguageClause(
                        org.springframework.context.i18n.LocaleContextHolder
                                .getLocale().toLanguageTag());
        assertTrue(head.endsWith(tail),
                "assembly tail must end with exactly one output-language clause");
        verify(coreGateway, never()).getSysConfig(anyString());
    }

    @Test
    void faceSegmentsComeFromTheSharedAlwaysOnDoors() {
        assertEquals(ExhaustiveRecallDirectives.block()
                        + RequirementGranularityContract.block(
                                RequirementGranularityContract.Face.CONTRACT),
                service.recallSegment() + service.granularitySegment(),
                "face segments are the shared always-on door bytes, no second spelling");
        verify(coreGateway, never()).getSysConfig(anyString());
    }
}
