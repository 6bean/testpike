package com.sixbean.testpike.core.cost.api.controller;

import com.sixbean.testpike.core.common.domain.component.AfterCommitExecutor;
import com.sixbean.testpike.core.common.domain.component.ProjectOwners;
import com.sixbean.testpike.core.cost.api.dto.CostGateView;
import com.sixbean.testpike.core.cost.api.dto.CostWaterView;
import com.sixbean.testpike.core.cost.domain.component.CostBreakGuard;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The internal cost read doors behind the adaptive round budget gate: the water
 * row and the generation verdict both answer from the single budget judgement,
 * so the caller never re-derives the policy.
 */
class CostInternalGateDoorTest {

    private static final long PROJECT_ID = 7L;

    private static CostInternalController controller(CostService costService, CostBreakGuard guard) {
        return new CostInternalController(costService, guard);
    }

    @Test
    void mapsUnderTheInternalCostPrefix() {
        assertEquals("/internal/cost", CostInternalController.class.getAnnotation(RequestMapping.class).value()[0]);
    }

    @Test
    void waterDoorReturnsTheSingleWaterRow() {
        CostService costService = mock(CostService.class);
        CostWaterView water = new CostWaterView("2026-12", 1200L, 5000L, 80, true, false);
        when(costService.waterLevel(PROJECT_ID)).thenReturn(water);
        CostWaterView got = controller(costService, mock(CostBreakGuard.class)).water(PROJECT_ID).getData();
        assertEquals(water, got);
    }

    @Test
    void generationGateDoorReturnsTheGuardVerdict() {
        CostBreakGuard guard = mock(CostBreakGuard.class);
        CostGateView open = new CostGateView(true, null, 1200L, 5000L);
        when(guard.gate(PROJECT_ID)).thenReturn(open);
        assertEquals(open, controller(mock(CostService.class), guard).generationGate(PROJECT_ID).getData());
    }

    @Test
    void guardAllowsWhenNoBudgetIsConfigured() {
        CostService costService = mock(CostService.class);
        when(costService.waterLevel(PROJECT_ID)).thenReturn(new CostWaterView("2026-12", 900L, 0L, 80, true, false));
        CostGateView gate = guard(costService).gate(PROJECT_ID);
        assertTrue(gate.allowed());
        assertEquals(0L, gate.budgetCents());
    }

    @Test
    void guardRefusesAnExhaustedBudgetWithTheReasonTheCallerShows() {
        CostService costService = mock(CostService.class);
        when(costService.waterLevel(PROJECT_ID)).thenReturn(new CostWaterView("2026-12", 5000L, 5000L, 80, true, false));
        CostGateView gate = guard(costService).gate(PROJECT_ID);
        assertFalse(gate.allowed());
        assertTrue(gate.reason() != null && gate.reason().contains("成本中心"), gate.reason());
        assertEquals(5000L, gate.costCents());
    }

    @Test
    void guardAllowsWhileTheBreakSwitchIsOffOrAnOverrideIsActive() {
        CostService breakOff = mock(CostService.class);
        when(breakOff.waterLevel(PROJECT_ID)).thenReturn(new CostWaterView("2026-12", 6000L, 5000L, 80, false, false));
        assertTrue(guard(breakOff).gate(PROJECT_ID).allowed());

        CostService overridden = mock(CostService.class);
        when(overridden.waterLevel(PROJECT_ID)).thenReturn(new CostWaterView("2026-12", 6000L, 5000L, 80, true, true));
        assertTrue(guard(overridden).gate(PROJECT_ID).allowed());
    }

    private static CostBreakGuard guard(CostService costService) {
        return new CostBreakGuard(costService, mock(ProjectService.class), mock(ProjectOwners.class),
                mock(NotificationService.class), mock(AfterCommitExecutor.class));
    }
}
