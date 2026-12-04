package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The round budget door reads the core verdict instead of re-deriving the
 * policy: a refused gate ends the batch, and the per-batch cap compares the
 * month-to-date cost against the cost seen on the batch's first round.
 */
class AdaptiveRoundBudgetDoorTest {

    private static final long PROJECT_ID = 7L;

    private static CoreGateway.CostGateBrief gate(boolean allowed, long costCents) {
        return new CoreGateway.CostGateBrief(allowed, allowed ? null : "本月 Token 预算已用尽", costCents, 50000L);
    }

    private static CoreGateway gatewayReturning(CoreGateway.CostGateBrief... perRound) {
        CoreGateway gateway = mock(CoreGateway.class);
        var stub = when(gateway.costGenerationGate(PROJECT_ID));
        for (int i = 0; i < perRound.length - 1; i++) {
            stub = stub.thenReturn(perRound[i]);
        }
        stub.thenReturn(perRound[perRound.length - 1]);
        return gateway;
    }

    @Test
    void allowsEveryRoundWhenTheGateIsOpenAndNoBatchCapIsSet() {
        CoreGateway gateway = gatewayReturning(gate(true, 1000L));
        when(gateway.getSysConfig(AdaptiveRoundBudgetDoor.ROUND_BUDGET_CENTS_KEY)).thenReturn("0");
        AdaptiveRoundBudgetDoor door = new AdaptiveRoundBudgetDoor(gateway);
        assertTrue(door.allowsRound(PROJECT_ID, 1));
        assertTrue(door.allowsRound(PROJECT_ID, 2));
        assertTrue(door.allowsRound(PROJECT_ID, 3));
    }

    @Test
    void refusesWhenTheCoreGateIsClosed() {
        CoreGateway gateway = gatewayReturning(gate(false, 60000L));
        when(gateway.getSysConfig(AdaptiveRoundBudgetDoor.ROUND_BUDGET_CENTS_KEY)).thenReturn(null);
        assertFalse(new AdaptiveRoundBudgetDoor(gateway).allowsRound(PROJECT_ID, 1));
    }

    @Test
    void failsOpenWhenTheGateCannotBeReadAndCoreKeepsTheHardBreak() {
        CoreGateway unreadable = mock(CoreGateway.class);
        when(unreadable.costGenerationGate(PROJECT_ID)).thenReturn(null);
        assertTrue(new AdaptiveRoundBudgetDoor(unreadable).allowsRound(PROJECT_ID, 1));

        CoreGateway throwing = mock(CoreGateway.class);
        when(throwing.costGenerationGate(PROJECT_ID)).thenThrow(new IllegalStateException("core down"));
        assertTrue(new AdaptiveRoundBudgetDoor(throwing).allowsRound(PROJECT_ID, 1));
    }

    @Test
    void stopsTheBatchOnceTheBatchCapIsSpent() {
        CoreGateway gateway = gatewayReturning(gate(true, 1000L), gate(true, 1300L), gate(true, 1600L));
        when(gateway.getSysConfig(AdaptiveRoundBudgetDoor.ROUND_BUDGET_CENTS_KEY)).thenReturn("500");
        AdaptiveRoundBudgetDoor door = new AdaptiveRoundBudgetDoor(gateway);
        assertTrue(door.allowsRound(PROJECT_ID, 1));
        assertTrue(door.allowsRound(PROJECT_ID, 2));
        assertFalse(door.allowsRound(PROJECT_ID, 3));
    }

    @Test
    void theBatchBaselineIsTheFirstRoundReadingNotZero() {
        CoreGateway gateway = gatewayReturning(gate(true, 9000L), gate(true, 9200L));
        when(gateway.getSysConfig(AdaptiveRoundBudgetDoor.ROUND_BUDGET_CENTS_KEY)).thenReturn("500");
        AdaptiveRoundBudgetDoor door = new AdaptiveRoundBudgetDoor(gateway);
        assertTrue(door.allowsRound(PROJECT_ID, 1));
        assertTrue(door.allowsRound(PROJECT_ID, 2));
    }
}
