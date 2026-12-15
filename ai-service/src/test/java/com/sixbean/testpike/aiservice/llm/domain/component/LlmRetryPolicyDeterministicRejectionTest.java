package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A deterministic provider rejection (HTTP 4xx other than timeout / rate
 * limit) must fail on the first attempt instead of repeating the same answer
 * three times behind a retry budget.
 */
class LlmRetryPolicyDeterministicRejectionTest {

    @Test
    void nonRetryableFailureStopsAfterFirstAttempt() {
        AtomicInteger calls = new AtomicInteger();
        ServiceException error = new ServiceException(
                "AI provider call failed: Model not exist. (HTTP 404)", BizErrorCode.AI_PROVIDER_ERROR)
                .nonRetryable();

        ServiceException thrown = assertThrows(ServiceException.class,
                () -> new LlmRetryPolicy(3, 1, 1).executeGeneric(() -> {
                    calls.incrementAndGet();
                    throw error;
                }));

        assertEquals(1, calls.get(), "deterministic rejection must not be retried");
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, thrown.getCode());
        assertEquals("AI provider call failed: Model not exist. (HTTP 404)", thrown.getMessage(),
                "fail-fast surfaces the provider verdict untouched instead of a retry timeline");
    }

    @Test
    void retryableFailureStillWalksTheBudget() {
        AtomicInteger calls = new AtomicInteger();
        ServiceException error = new ServiceException(
                "AI provider call failed: 503", BizErrorCode.AI_PROVIDER_ERROR);

        assertThrows(ServiceException.class, () -> new LlmRetryPolicy(3, 1, 1).executeGeneric(() -> {
            calls.incrementAndGet();
            throw error;
        }));

        assertEquals(3, calls.get(), "transient provider failures keep the historical retry budget");
    }
}
