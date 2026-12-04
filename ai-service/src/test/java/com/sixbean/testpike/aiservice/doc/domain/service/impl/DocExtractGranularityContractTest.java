package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.RequirementGranularityContract;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The extraction face must ride the requirement-granularity block: shipped
 * default ON, the block text is byte-identical to the single-source piece and
 * sits after the recall paragraph, before input isolation; the OFF state keeps
 * zero bytes of it so the legacy prompt stays reproducible.
 */
class DocExtractGranularityContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final DocExtractServiceImpl service = new DocExtractServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper());

    @Test
    void granularityBlockRidesThePromptOnTheShippedDefault() {
        when(coreGateway.getSysConfig(DocExtractServiceImpl.KEY_RECALL_DIRECTIVE_ENABLED))
                .thenReturn(null);

        String prompt = service.buildSystemPrompt();
        String block = RequirementGranularityContract.block(RequirementGranularityContract.Face.REQUIREMENT);

        assertTrue(prompt.contains(block), "block bytes must equal the single-source piece");
        assertTrue(prompt.indexOf("【穷尽召回】") < prompt.indexOf(block),
                "granularity follows the recall paragraph");
        assertTrue(prompt.indexOf(block) < prompt.indexOf("【输入隔离】"),
                "input isolation keeps the last slot");
    }

    @Test
    void switchOffInjectsZeroGranularityBytes() {
        when(coreGateway.getSysConfig(DocExtractServiceImpl.KEY_RECALL_DIRECTIVE_ENABLED))
                .thenReturn("false");

        String prompt = service.buildSystemPrompt();

        assertFalse(prompt.contains("【产出粒度】"), "off state carries no granularity text");
        assertFalse(prompt.contains(RequirementGranularityContract.CLAUSE_ATOMIC_JUDGEMENT),
                "off state is byte-identical to the legacy instruction face");
    }

    @Test
    void promptGenerationMovesWhenTheGranularityFaceIsEdited() {
        when(coreGateway.getSysConfig(DocExtractServiceImpl.KEY_RECALL_DIRECTIVE_ENABLED))
                .thenReturn("true");
        String on = service.promptGeneration();
        when(coreGateway.getSysConfig(DocExtractServiceImpl.KEY_RECALL_DIRECTIVE_ENABLED))
                .thenReturn("false");
        String off = service.promptGeneration();

        assertEquals(12, on.length(), "generation tag width stays fixed");
        assertFalse(on.equals(off), "instruction face change must re-burn the caches");
    }
}
