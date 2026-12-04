package com.sixbean.testpike.aiservice.gen.api.controller;

import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunRequest;
import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunResult;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundCaseGenerator;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundOutcome;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundStopReason;
import com.sixbean.testpike.aiservice.gen.domain.service.AdaptiveRoundRunService;
import com.sixbean.testpike.aiservice.gen.domain.service.impl.AdaptiveRoundRunServiceImpl;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Adaptive-round internal door contract: the thin controller forwards the body
 * untouched, the run service refuses a blank seed before any target call, and a
 * finished batch maps onto the door shape without reshaping the outcome.
 * <p>The generator is the isolated seam at L2; the live model plus real target
 * hop rides the L3 window.
 */
class AdaptiveRoundDoorContractTest {

    private final AdaptiveRoundRunService runService = mock(AdaptiveRoundRunService.class);

    private final AdaptiveRoundInternalController controller =
            new AdaptiveRoundInternalController(runService);

    @Test
    void controllerForwardsTheBodyUntouched() {
        AdaptiveRoundRunResult result = new AdaptiveRoundRunResult("ALL_COVERED", 2, 0, "Q1: seed");
        when(runService.run(any())).thenReturn(result);

        Response<AdaptiveRoundRunResult> response = controller.run(
                new AdaptiveRoundRunRequest(7L, 9L, "api", "login flow", "reach the home page"));

        ArgumentCaptor<AdaptiveRoundRunRequest> captor =
                ArgumentCaptor.forClass(AdaptiveRoundRunRequest.class);
        verify(runService).run(captor.capture());
        assertEquals(7L, captor.getValue().projectId());
        assertEquals(9L, captor.getValue().taskId());
        assertEquals("api", captor.getValue().targetType());
        assertEquals("login flow", captor.getValue().seedScenario());
        assertEquals("reach the home page", captor.getValue().acceptanceCriteria());
        assertEquals(result, response.getData(), "door body must pass through without reshaping");
    }

    @Test
    void blankSeedIsRefusedBeforeAnyTargetCall() {
        AdaptiveRoundCaseGenerator generator = mock(AdaptiveRoundCaseGenerator.class);
        AdaptiveRoundRunServiceImpl service = new AdaptiveRoundRunServiceImpl(generator);

        ServiceException failure = assertThrows(ServiceException.class,
                () -> service.run(new AdaptiveRoundRunRequest(7L, 9L, "api", "   ", "criteria")));

        assertTrue(failure.getMessage().contains("seedScenario"),
                "refusal must name the missing input: " + failure.getMessage());
        verifyNoInteractions(generator);
    }

    @Test
    void outcomeMapsToTheDoorShapeAndBlankTargetFallsBackToApi() {
        AdaptiveRoundCaseGenerator generator = mock(AdaptiveRoundCaseGenerator.class);
        AdaptiveRoundRunServiceImpl service = new AdaptiveRoundRunServiceImpl(generator);
        when(generator.generate(7L, 9L, "api", "login flow", "reach the home page"))
                .thenReturn(new AdaptiveRoundOutcome(AdaptiveRoundStopReason.ALL_COVERED, 0,
                        List.of()));

        AdaptiveRoundRunResult result = service.run(
                new AdaptiveRoundRunRequest(7L, 9L, " ", "login flow", "reach the home page"));

        assertEquals("ALL_COVERED", result.stopReason());
        assertEquals(0, result.rounds());
        assertEquals(0, result.flatRounds());
        verify(generator).generate(7L, 9L, "api", "login flow", "reach the home page");
    }
}
