package com.sixbean.testpike.aiservice.gen.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.idempotent.ConsumeOutcome;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.mq.AiGenMessage;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Consumer-side locale binding proof : the
 * generation turn runs with the message-carried UI locale bound to the
 * pooled listener thread (same single shape as the classify/chat/explore
 * consumers, R40), and the previous value is restored afterwards so the next
 * unrelated task on the thread never inherits a leaked locale.
 */
class AiGenConsumerLocaleBindingTest {

    private final AiGenIdempotentRunner idempotentRunner = mock(AiGenIdempotentRunner.class);
    private final MqIdempotentConsumeSupport consumeSupport = mock(MqIdempotentConsumeSupport.class);
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final AiGenConsumer consumer =
            new AiGenConsumer(idempotentRunner, consumeSupport, coreGateway);

    @Test
    void englishMessageBindsTheEnglishTrackForTheWholeTurn() {
        AtomicReference<String> boundDuringRun = new AtomicReference<>();
        AiGenMessage message = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null, 0, "en-US");
        when(consumeSupport.consumeOnce(anyString(), anyString(), any(), anyLong()))
                .thenAnswer(invocation -> {
                    invocation.getArgument(2, java.util.function.Supplier.class).get();
                    return ConsumeOutcome.PROCESSED;
                });
        when(idempotentRunner.run(any(AiGenMessage.class), anyString()))
                .thenAnswer(invocation -> {
                    boundDuringRun.set(org.springframework.context.i18n.LocaleContextHolder
                            .getLocale().toLanguageTag());
                    return "tok";
                });
        String preTurnTag = org.springframework.context.i18n.LocaleContextHolder
                .getLocale().toLanguageTag();
        consumer.onMessage(message);
        assertEquals("en-US", boundDuringRun.get(),
                "the generation turn sees the message locale");
        // The scope restores whatever the pooled thread had before the turn
        // (the JVM default in a bare test context, not a forced zh-CN) — the
        // contract under proof is "no locale leaks onward", so the assertion
        // compares against the pre-call baseline, not a fixed tag.
        assertEquals(preTurnTag, org.springframework.context.i18n.LocaleContextHolder
                        .getLocale().toLanguageTag(),
                "the pooled thread keeps its pre-turn locale after the turn");
    }

    @Test
    void legacyMessageWithoutLocaleBindsTheChineseDefault() {
        AtomicReference<String> boundDuringRun = new AtomicReference<>();
        AiGenMessage legacy = new AiGenMessage(1L, 2L, 3L, 1, "req", null, null);
        when(consumeSupport.consumeOnce(anyString(), anyString(), any(), anyLong()))
                .thenAnswer(invocation -> {
                    invocation.getArgument(2, java.util.function.Supplier.class).get();
                    return ConsumeOutcome.PROCESSED;
                });
        when(idempotentRunner.run(any(AiGenMessage.class), anyString()))
                .thenAnswer(invocation -> {
                    boundDuringRun.set(org.springframework.context.i18n.LocaleContextHolder
                            .getLocale().toLanguageTag());
                    return "tok";
                });
        consumer.onMessage(legacy);
        assertEquals("zh-CN", boundDuringRun.get());
    }
}
