package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmOutputCapabilityLedger;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.common.util.ScriptStyleContract;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Stage-2 revision anchoring: a revision round must act on the draft it just
 * produced. The live STEP_DESC retry burst proved the reviser closure dropped
 * the draft and rebuilt the whole prompt from scratch, so step-numbered
 * disputes ("add a description to step N") had no referent and every round
 * diverged again. Alongside it, the hard-rule segment exported by
 * ScriptStyleContract (the same source the checker enforces) must ride every
 * stage-2 ring pass so the generation prompt carries the positive contract
 * instead of discovering the rejection after the fact.
 * <p>L2 stance (shared with the sibling suites): infrastructure mocks only,
 * every judgement component (validator, ring, style contract) real.
 */
class Stage2RevisionDraftAnchorTest {

    private static final long TASK_ID = 66510L;
    private static final long PROJECT_ID = 201061L;
    private static final long OPERATOR_ID = 12L;
    private static final long NEW_CASE_ID = 930010L;

    /** Stage-1 answer that converges, so the flow reaches the script channel. */
    private static final String CLEAN_CASE = """
            {"title":"Login","precondition":"login page ready",
             "steps":[{"stepNo":1,"description":"type credentials","isAssert":0},
                      {"stepNo":2,"description":"assert home page","isAssert":1}],
             "expectedResult":"home shown","priority":0,"confidence":1,"endType":"web"}""";

    /** The caseId doubles as the draft marker the revision prompt must carry. */
    private static final String DRAFT_ANCHOR_CASE_ID = "TC-anchor-66510";

    /**
     * A draft that never converges: goto without url is a format-class
     * violation, so the ring re-rides and every pass answers this shape.
     */
    private static final String DRAFT_SHAPE_BROKEN = """
            {"version":"v2","caseId":"TC-anchor-66510",
             "env":{"ENV":"dev","DATA":"default"},
             "setup":[{"action":"goto","description":"open login page"}],
             "steps":[
               {"action":"wait","description":"wait form","target":{"css":"#username","chain":["css"]},"state":"visible"},
               {"action":"expect","description":"assert home","target":{"text":"home"},"value":"home"}]}""";

    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain chain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter router = GenWiringHarness.mockLlmRouter();
    private final LlmOutputCapabilityLedger ledger = mock(LlmOutputCapabilityLedger.class);
    private final List<ChatCompletionRequest> ringCalls = new ArrayList<>();

    /** Route every wire pass by its system face; the ring always answers broken. */
    private void stub() {
        when(router.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "anchor", "zh-CN", 0));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                Map.of("id", NEW_CASE_ID, "caseNo", "TC-anchor-1"));
        // Targeted repair budget stays 0 here: this suite pins the ring wire
        // itself, the re-fill seam has its own sibling suite.
        when(coreGateway.getSysConfig(any())).thenAnswer(inv ->
                AiGenServiceImpl.FORMAT_REPAIR_ROUNDS_KEY.equals(inv.getArgument(0))
                        ? "0" : null);
        when(chain.chatHandle(any(), eq(PROJECT_ID), any())).thenAnswer(inv -> {
            ChatCompletionRequest r = inv.getArgument(0);
            String system = r.messages().get(0).content();
            if (system.contains("STAGE1_CASE_JSON")) {
                return GenWiringHarness.handle(CLEAN_CASE);
            }
            ringCalls.add(r);
            return GenWiringHarness.handle(DRAFT_SHAPE_BROKEN);
        });
    }

    private String userPrompt(int index) {
        return ringCalls.get(index).messages().get(1).content();
    }

    /** Run the order; the budget-off rejection is the expected legacy shape. */
    private void runFlow() {
        try {
            GenWiringHarness.assembleWithCapabilityLedger(coreGateway, chain, router, ledger)
                    .generate(new AiGenMessage(TASK_ID, PROJECT_ID, OPERATOR_ID, 1,
                            "login requirement", null, null));
        } catch (RuntimeException rejected) {
            // Ring calls are captured before the order-level rejection lands.
        }
    }

    @Test
    void revisionPassCarriesThePreviousDraft() {
        stub();
        runFlow();
        assertTrue(ringCalls.size() >= 2,
                "the ring must re-ride at least one revision pass, got " + ringCalls.size());
        assertTrue(userPrompt(1).contains(DRAFT_ANCHOR_CASE_ID),
                "a revision pass without the previous draft cannot act on "
                        + "step-numbered disputes; the named draft must ride the prompt");
    }

    @Test
    void everyRingPassCarriesTheStyleHardRulesSegment() {
        stub();
        runFlow();
        assertTrue(ringCalls.size() >= 1, "the script channel must have run");
        String segment = ScriptStyleContract.hardRulesPromptSegment();
        for (int i = 0; i < ringCalls.size(); i++) {
            assertTrue(userPrompt(i).contains(segment),
                    "ring pass " + i + " must carry the single-source hard-rules segment");
        }
    }
}
