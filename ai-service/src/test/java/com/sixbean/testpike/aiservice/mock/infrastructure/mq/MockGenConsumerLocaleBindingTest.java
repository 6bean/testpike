package com.sixbean.testpike.aiservice.mock.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.idempotent.ConsumeOutcome;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.mq.MockGenMessage;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Consumer-side locale binding proof : the drafting
 * turn runs with the message-carried UI locale bound to the pooled listener
 * thread (same single shape as the gen/chat/classify/explore consumers, R40),
 * and the previous value is restored afterwards so the next unrelated task on
 * the thread never inherits a leaked locale.
 */
class MockGenConsumerLocaleBindingTest {

    private final MockGenIdempotentRunner idempotentRunner = mock(MockGenIdempotentRunner.class);
    private final MqIdempotentConsumeSupport consumeSupport =
            mock(MqIdempotentConsumeSupport.class);
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final MockGenConsumer consumer =
            new MockGenConsumer(idempotentRunner, consumeSupport, coreGateway);

    private void stubConsumeRunningTheTask(AtomicReference<String> boundDuringRun) {
        when(consumeSupport.consumeOnce(anyString(), anyString(), any(), anyLong()))
                .thenAnswer(invocation -> {
                    invocation.getArgument(2, Supplier.class).get();
                    return ConsumeOutcome.PROCESSED;
                });
        when(idempotentRunner.run(any(MockGenMessage.class), anyString()))
                .thenAnswer(invocation -> {
                    boundDuringRun.set(LocaleContextHolder.getLocale().toLanguageTag());
                    return "tok";
                });
    }

    @Test
    void englishMessageBindsTheEnglishTrackForTheWholeTurn() {
        AtomicReference<String> boundDuringRun = new AtomicReference<>();
        stubConsumeRunningTheTask(boundDuringRun);
        MockGenMessage message =
                new MockGenMessage(1L, 2L, 3L, "nl-stub", 4L, "tok", "en-US");
        String preTurnTag = LocaleContextHolder.getLocale().toLanguageTag();
        consumer.onMessage(message);
        assertEquals("en-US", boundDuringRun.get(),
                "the drafting turn sees the message locale");
        // The contract under proof is "no locale leaks onward", so the
        // restore assertion compares against the pre-call baseline.
        assertEquals(preTurnTag, LocaleContextHolder.getLocale().toLanguageTag(),
                "the pooled thread keeps its pre-turn locale after the turn");
    }

    @Test
    void legacyMessageWithoutLocaleBindsTheChineseDefault() {
        AtomicReference<String> boundDuringRun = new AtomicReference<>();
        stubConsumeRunningTheTask(boundDuringRun);
        consumer.onMessage(new MockGenMessage(1L, 2L, 3L, "spec-sync", 4L, "tok"));
        assertEquals("zh-CN", boundDuringRun.get());
    }
}
