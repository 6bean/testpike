package com.sixbean.testpike.core.appauto.api.controller;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.domain.service.AppautoTakeoverService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class AppautoTakeoverInputProtocolTest {

    private final AppautoTakeoverService takeoverService = mock(AppautoTakeoverService.class);
    private final AppautoTakeoverInputInternalController controller =
            new AppautoTakeoverInputInternalController(takeoverService);

    private static void assertAsciiOnly(String message) {
        assertTrue(message.chars().allMatch(c -> c < 128), "message must stay ASCII: " + message);
    }

    private static ServiceException capture(Runnable call) {
        return assertThrows(ServiceException.class, call::run);
    }

    @Test
    void enqueueWithoutCommandsNamesTheFieldAndTheRetryEntry() {
        ServiceException error = capture(() -> controller.enqueue(Map.of("requestId", 1L, "operatorId", 2L)));
        assertEquals("appauto.takeover.input.err.commandsRequired", error.getMessageKey());
        assertEquals(BizErrorCode.VALIDATION_ERROR, error.getCode());
        assertAsciiOnly(error.getMessage());
    }

    @Test
    void enqueueMissingRequestIdNamesTheFieldKey() {
        ServiceException error = capture(() -> controller.enqueue(Map.of("commands", List.of(), "operatorId", 2L)));
        assertEquals("appauto.takeover.input.err.missingRequestId", error.getMessageKey());
        assertAsciiOnly(error.getMessage());
    }

    @Test
    void enqueueMissingOperatorIdNamesTheFieldKey() {
        ServiceException error = capture(() -> controller.enqueue(Map.of("commands", List.of(), "requestId", 1L)));
        assertEquals("appauto.takeover.input.err.missingOperatorId", error.getMessageKey());
        assertAsciiOnly(error.getMessage());
    }

    @Test
    void pollMissingExecutorIdNamesTheFieldKey() {
        ServiceException error = capture(() -> controller.poll(Map.of("requestId", 1L)));
        assertEquals("appauto.takeover.input.err.missingExecutorId", error.getMessageKey());
        assertAsciiOnly(error.getMessage());
    }

    @Test
    void pollNonNumericValueCarriesTheRawValueAsParam() {
        ServiceException error = capture(() -> controller.poll(Map.of("executorId", "abc")));
        assertEquals("appauto.takeover.input.err.nonNumeric", error.getMessageKey());
        assertEquals("executorId", error.getParams()[0]);
        assertEquals("abc", error.getParams()[1]);
        assertAsciiOnly(error.getMessage());
    }

    @Test
    void pollNonNumericLimitNamesTheLimitField() {
        ServiceException error = capture(() -> controller.poll(Map.of("executorId", 7L, "limit", "ten")));
        assertEquals("appauto.takeover.input.err.nonNumeric", error.getMessageKey());
        assertArrayEquals(new Object[]{"limit", "ten"}, error.getParams());
        assertAsciiOnly(error.getMessage());
    }
}
