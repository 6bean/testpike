package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * bidirectional fixtures for the single-source
 * timeout-family detector shared by the spec and judge group fan-outs:
 * every accepting shape must actually be recognised (a detector that only
 * matches one spelling silently un-trips the run signal), and the
 * non-timeout shapes must stay outside so the fail-closed vocabulary of
 * format failures is never folded into a timeout attribution.
 */
class LlmTimeoutsTest {

    @Test
    void aiTimeoutRefusalIsRecognised() {
        assertTrue(LlmTimeouts.isTimeoutFamily(
                new ServiceException("provider call timed out for this group", BizErrorCode.AI_TIMEOUT)));
    }

    @Test
    void socketTimeoutDeepInCauseChainIsRecognised() {
        RuntimeException transportFailure = new RuntimeException("read timeout",
                new IllegalStateException("outer wrapper", new SocketTimeoutException("read timed out")));
        assertTrue(LlmTimeouts.isTimeoutFamily(transportFailure));
    }

    @Test
    void aiTimeoutWrappedInAnotherFailureIsRecognised() {
        RuntimeException wrapped = new RuntimeException("fan-out wrapper",
                new ServiceException("provider call timed out", BizErrorCode.AI_TIMEOUT));
        assertTrue(LlmTimeouts.isTimeoutFamily(wrapped));
    }

    @Test
    void formatErrorAndPlainFailuresStayOutsideTheFamily() {
        assertFalse(LlmTimeouts.isTimeoutFamily(new ServiceException("provider connect failed",
                BizErrorCode.AI_FORMAT_ERROR)));
        assertFalse(LlmTimeouts.isTimeoutFamily(new IllegalStateException("parse failure")));
        assertFalse(LlmTimeouts.isTimeoutFamily(null));
    }

    @Test
    void selfReferencingCauseCycleTerminatesAndStaysNegative() {
        RuntimeException cycle = new RuntimeException("self-reference") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };
        assertFalse(LlmTimeouts.isTimeoutFamily(cycle));
    }
}
