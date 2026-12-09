package com.sixbean.testpike.aiservice.llm.infrastructure.client;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Timeout-signal taxonomy tests (CI run 88 tail: the header-stall exchange
 * deadline surfaced as 50201 instead of 50401 because Spring/JDK wrapping
 * depths differ between environments — the timeout cause can sit below the
 * first link of the exception chain). Pins that the shared classifier reads
 * the whole bounded cause chain, keeps direct-cause behaviour, rejects
 * unrelated chains, and never spins on a cyclic chain.
 */
class OpenAiCompatClientTimeoutSignalTest {

    @Test
    void directTimeoutCausesStillClassifyAsTimeout() {
        assertTrue(OpenAiCompatClient.timeoutSignal(new SocketTimeoutException("read timed out")));
        assertTrue(OpenAiCompatClient.timeoutSignal(new java.net.http.HttpTimeoutException("request timed out")));
        assertTrue(OpenAiCompatClient.timeoutSignal(new TimeoutException("orTimeout fired")));
    }

    @Test
    void nestedTimeoutCauseBelowIoWrappingClassifiesAsTimeout() {
        IOException wrapped = new IOException("HTTP/1.1 header parser received no bytes",
                new java.net.http.HttpTimeoutException("request timed out"));
        assertTrue(OpenAiCompatClient.timeoutSignal(wrapped),
                "a deadline breach wrapped one layer deeper must keep the 50401 semantics");
        IOException twiceWrapped = new IOException("exchange failed", wrapped);
        assertTrue(OpenAiCompatClient.timeoutSignal(twiceWrapped));
    }

    @Test
    void exchangeDeadlineCancellationClassifiesAsTimeout() {
        // Spring's pre-header bound is a cancel of the response future (TimeoutHandler),
        // so Future.get() can surface CancellationException instead of a timeout type;
        // which of the two shapes wins is a race (measured 2026-12-09: one run in ten
        // classified the same stall as provider error 50201).
        assertTrue(OpenAiCompatClient.timeoutSignal(
                new java.util.concurrent.CancellationException("exchange cancelled")));
        assertTrue(OpenAiCompatClient.timeoutSignal(
                new ResourceAccessException("I/O error on POST request",
                        new IOException("exchange deadline cancelled the call",
                                new java.util.concurrent.CancellationException("exchange cancelled")))),
                "the cancelled exchange keeps the model-timeout semantics after wrapping");
    }

    @Test
    void unrelatedCauseChainIsNotATimeout() {
        IOException notTimeout = new IOException("connection reset",
                new IllegalStateException("bad state"));
        assertFalse(OpenAiCompatClient.timeoutSignal(notTimeout));
    }

    @Test
    void cyclicCauseChainTerminatesAndReportsNoTimeout() {
        IOException first = new IOException("chain A");
        IOException second = new IOException("chain B", first);
        first.initCause(second);
        assertFalse(OpenAiCompatClient.timeoutSignal(first),
                "the walk must be bounded and never loop on a cyclic chain");
    }

    @Test
    void accessErrorNestedTimeoutStillReadsAsModelTimeoutSignal() {
        ResourceAccessException nested = new ResourceAccessException("I/O error on POST request",
                new IOException("header parser received no bytes",
                        new TimeoutException("exchange budget")));
        // The stall-deadline shape CI run 88 hit: the taxonomy entry (shared by
        // chat/embed/stream/probe) must read the timeout below the first link.
        assertTrue(OpenAiCompatClient.timeoutSignal(nested.getCause()),
                "a stall deadline recorded deeper in the chain keeps 50401 semantics");

        ResourceAccessException unreachable = new ResourceAccessException("I/O error on POST request",
                new IOException("connection refused"));
        assertFalse(OpenAiCompatClient.timeoutSignal(unreachable.getCause()),
                "a genuinely unreachable upstream keeps 50201 semantics");
    }
}
