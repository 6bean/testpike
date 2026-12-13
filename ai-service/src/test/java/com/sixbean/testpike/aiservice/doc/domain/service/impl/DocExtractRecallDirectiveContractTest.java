package com.sixbean.testpike.aiservice.doc.domain.service.impl;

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
 * mechanical contract for the exhaustive-recall clauses:
 * after the governance key was retired, each of the four sentences rides
 * the extraction system prompt verbatim from the shared always-on doors
 * with zero governance reads, and the disk-cache token carries a prompt-face
 * generation tag that re-hashes whenever the instruction face changes (a
 * clause edition must never reuse pinned items).
 */
class DocExtractRecallDirectiveContractTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final DocExtractServiceImpl service = new DocExtractServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper());

    @Test
    void promptAlwaysCarriesTheSharedBlockBytesAndNeverReadsGovernance() {
        String prompt = service.buildSystemPrompt();

        for (String clause : ExhaustiveRecallDirectives.CLAUSES) {
            assertTrue(prompt.contains(clause), "四句字面逐枚入 prompt，缺: " + clause);
        }
        assertTrue(prompt.contains(ExhaustiveRecallDirectives.block()),
                "注入段字节必须等于公共件 block，禁另一份拼写");
        verify(coreGateway, never()).getSysConfig(anyString());
    }

    @Test
    void recallParagraphSitsBetweenOutputContractAndInputIsolation() {
        String prompt = service.buildSystemPrompt();

        assertTrue(prompt.indexOf("只输出 JSON。") < prompt.indexOf("【穷尽召回】"),
                "召回段在输出契约句之后");
        assertTrue(prompt.indexOf("【穷尽召回】") < prompt.indexOf("【输入隔离】"),
                "输入隔离段保持末位");
    }

    @Test
    void cacheTokenCarriesThePromptGenerationTagInsideColumnWidth() {
        String generation = service.promptGeneration();
        assertTrue(generation.matches("[0-9a-f]{12}"), "轮次位=12 位十六进制: " + generation);
        assertEquals(generation, service.promptGeneration(), "同一 prompt 面轮次稳定");

        String token = service.cacheToken("0b6a2f24-3f0e-4d59-9c33-000000000001");
        assertEquals("0b6a2f24-3f0e-4d59-9c33-000000000001:" + generation, token);
        assertTrue(token.length() <= 64, "UUID36+':'+12 必须落进 VARCHAR(64): " + token.length());
    }

    @Test
    void faceSegmentsComeFromTheSharedAlwaysOnDoors() {
        assertEquals(ExhaustiveRecallDirectives.block()
                        + RequirementGranularityContract.block(
                                RequirementGranularityContract.Face.REQUIREMENT),
                service.recallSegment() + service.granularitySegment(),
                "face segments are the shared door bytes, no second spelling");
        verify(coreGateway, never()).getSysConfig(anyString());
    }
}
