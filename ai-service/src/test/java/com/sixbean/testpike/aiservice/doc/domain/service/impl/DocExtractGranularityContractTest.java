package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.RequirementGranularityContract;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The extraction face must ride the requirement-granularity block: after the
 * governance key was retired the block is always appended, byte-identical to
 * the single-source piece, and sits after the recall paragraph, before input
 * isolation, with zero governance reads.
 */
class DocExtractGranularityContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final DocExtractServiceImpl service = new DocExtractServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper());

    @Test
    void granularityBlockAlwaysRidesThePromptTailFromTheSharedSource() {
        String prompt = service.buildSystemPrompt();
        String block = RequirementGranularityContract.block(RequirementGranularityContract.Face.REQUIREMENT);

        assertTrue(prompt.contains(block), "block bytes must equal the single-source piece");
        assertTrue(prompt.indexOf("【穷尽召回】") < prompt.indexOf(block),
                "granularity follows the recall paragraph");
        assertTrue(prompt.indexOf(block) < prompt.indexOf("【输入隔离】"),
                "input isolation keeps the last slot");
        verify(coreGateway, never()).getSysConfig(anyString());
    }
}
