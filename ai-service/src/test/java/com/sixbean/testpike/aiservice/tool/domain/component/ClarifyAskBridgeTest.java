package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Contract of the exploration-side clarification adapter: every decision and
 * every argument read is the dialog tool's own implementation, so the card the
 * exploration run lands can never drift from the card the chat surface shows.
 */
class ClarifyAskBridgeTest {

    private static final String CARD = "{\"question\":\"Which date range should be used?\","
            + "\"options\":[\"last week\",\"last month\"],\"missingSlot\":\"date range\"}";

    @Test
    void definitionAndRoutingComeFromTheDialogTool() {
        ChatToolDef def = ClarifyAskBridge.toolDef();

        assertNotNull(def.function(), "the definition must carry a function body");
        assertEquals(ClarifyTool.NAME, def.function().name());
        assertTrue(ClarifyAskBridge.isClarifyCall(ClarifyTool.NAME));
        assertFalse(ClarifyAskBridge.isClarifyCall("page-snapshot"));
    }

    @Test
    void acceptanceShapeIsReusedNotReparsed() {
        assertTrue(ClarifyAskBridge.isAcceptedShape(CARD));
        assertFalse(ClarifyAskBridge.isAcceptedShape(
                        "{\"question\":\"Which date range?\",\"options\":[\"only one\"]}"),
                "a single option is a statement, not a question");
        assertFalse(ClarifyAskBridge.isAcceptedShape("{\"options\":[\"a\",\"b\"]}"),
                "a card without a restatement would bait a click that clarifies nothing");
    }

    @Test
    void argumentReadsMatchTheDialogTool() {
        assertEquals(ClarifyTool.readQuestion(CARD), ClarifyAskBridge.question(CARD));
        assertEquals(ClarifyTool.readOptions(CARD), ClarifyAskBridge.options(CARD));
        assertEquals(ClarifyTool.readMissingSlot(CARD), ClarifyAskBridge.missingSlot(CARD));
        assertEquals(List.of("last week", "last month"), ClarifyAskBridge.options(CARD));
    }

    @Test
    void askFrameCarriesTheCardPayloadAndThePausePoint() {
        Map<String, Object> detail = ClarifyAskBridge.askDetail(CARD, 4);

        assertEquals(ClarifyAskBridge.ASK_KIND, detail.get("kind"));
        assertEquals("Which date range should be used?", detail.get("question"));
        assertEquals(List.of("last week", "last month"), detail.get("options"));
        assertEquals("date range", detail.get("slot"));
        assertEquals(4, detail.get("stepSeq"));
    }

    @Test
    void blankSlotIsOmittedFromTheFrame() {
        Map<String, Object> detail = ClarifyAskBridge.askDetail(
                "{\"question\":\"Which one?\",\"options\":[\"a\",\"b\"]}", 2);

        assertFalse(detail.containsKey("slot"), "an absent slot must not land as an empty field");
    }

    @Test
    void budgetReadsTheDialogKeyAndFallsBackToItsFactoryDefault() {
        CoreGateway gateway = mock(CoreGateway.class);
        when(gateway.getSysConfig(ClarifyTool.KEY_PER_TURN_MAX)).thenReturn("3");
        assertEquals(3, ClarifyAskBridge.readMaxPerRun(gateway));

        when(gateway.getSysConfig(ClarifyTool.KEY_PER_TURN_MAX)).thenReturn("not-a-number");
        assertEquals(ClarifyTool.DEFAULT_PER_TURN_MAX, ClarifyAskBridge.readMaxPerRun(gateway),
                "a garbage value must never take the channel down");
    }
}
