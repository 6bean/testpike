package com.sixbean.testpike.core.ai.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;
import com.sixbean.testpike.core.ai.domain.service.AdaptiveRoundService;
import com.sixbean.testpike.core.ai.domain.service.impl.AdaptiveRoundServiceImpl;
import com.sixbean.testpike.core.ai.infrastructure.remote.client.AiServiceAdaptiveRoundClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contract test of the adaptive multi-round bridge leg that carries the
 * user-facing entry to the ai-service door. Two seams are pinned here: the
 * internal door forwards the request object untouched (no field rebuilding, so
 * the wire contract stays the ai-service one), and the service guard rejects a
 * missing project before any downstream call happens.
 * <p>The live admin to core to ai-service chain rides the L3 window.
 */
class AdaptiveRoundBridgeTest {

    private final AdaptiveRoundService service = mock(AdaptiveRoundService.class);
    private final AdaptiveRoundInternalController controller =
            new AdaptiveRoundInternalController(service);
    private final AiServiceAdaptiveRoundClient client = mock(AiServiceAdaptiveRoundClient.class);

    @Test
    void doorForwardsTheWholeRequestAndReturnsTheResultUnchanged() {
        AdaptiveRoundBatchInput input = new AdaptiveRoundBatchInput(7L, 42L, "api",
                "seed scenario", "criterion one\ncriterion two");
        AdaptiveRoundBatchResult result =
                new AdaptiveRoundBatchResult("FLAT", 2, 1, "[{\"round\":1}]");
        when(service.run(input)).thenReturn(result);

        AdaptiveRoundBatchResult returned = controller.run(input).getData();

        verify(service).run(input);
        assertSame(result, returned);
        assertEquals("FLAT", returned.stopReason());
        assertEquals(2, returned.rounds());
        assertEquals(1, returned.flatRounds());
        assertEquals("[{\"round\":1}]", returned.transcript());
    }

    @Test
    void serviceDelegatesAllFiveFieldsToTheClient() {
        AdaptiveRoundBatchInput input = new AdaptiveRoundBatchInput(7L, 42L, "ui",
                "seed scenario", "criterion one");
        AdaptiveRoundBatchResult result = new AdaptiveRoundBatchResult("ALL_COVERED", 1, 0, "[]");
        when(client.runBatch(input)).thenReturn(result);

        AdaptiveRoundBatchResult returned = new AdaptiveRoundServiceImpl(client).run(input);

        verify(client).runBatch(input);
        assertSame(result, returned);
    }

    @Test
    void serviceRejectsNonPositiveProjectBeforeAnyDownstreamCall() {
        AdaptiveRoundServiceImpl impl = new AdaptiveRoundServiceImpl(client);

        assertThrows(ServiceException.class,
                () -> impl.run(new AdaptiveRoundBatchInput(0L, 42L, "api", "seed", "")));
        verifyNoInteractions(client);
    }
}
