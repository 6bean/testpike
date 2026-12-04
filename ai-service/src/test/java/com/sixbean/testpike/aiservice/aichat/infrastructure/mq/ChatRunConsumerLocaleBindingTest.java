package com.sixbean.testpike.aiservice.aichat.infrastructure.mq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.mq.AiChatRunMessage;

/**
 * Locale binding at the MQ door : the run message carries the UI locale of
 * the turn (an HTTP header cannot cross the broker), the consumer must
 * expose it through LocaleContextHolder for the whole turn so the single
 * assembly point stamps the output-language clause, and must restore the
 * thread's previous context afterwards — a leaked locale would render the
 * next unrelated turn on this pool thread in the wrong language.
 */
class ChatRunConsumerLocaleBindingTest {

    private final ChatRunIdempotentRunner idempotentRunner = mock(ChatRunIdempotentRunner.class);
    private final MqIdempotentConsumeSupport consumeSupport = mock(MqIdempotentConsumeSupport.class);
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final ChatRunConsumer consumer =
            new ChatRunConsumer(idempotentRunner, consumeSupport, coreGateway);

    @AfterEach
    void clearLocaleContext() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void englishRunTurnsTheConsumerThreadIntoTheEnUsTrackAndBack() {
        AiChatRunMessage englishRun = new AiChatRunMessage(1L, 2L, 3L, 4L,
                "please list the failing cases", List.of(), null, List.of(),
                List.of(), false, "en-US");
        AtomicReference<Locale> localeInsideTheTurn = bindAndConsume(englishRun);

        assertEquals("en-US", localeInsideTheTurn.get().toLanguageTag());
    }

    @Test
    void legacyPayloadWithoutLocaleRunsOnTheChineseDefaultTrack() {
        AiChatRunMessage legacyRun = new AiChatRunMessage(1L, 2L, 3L, 4L,
                "please check yesterday's failed cases", List.of(), null, List.of());
        AtomicReference<Locale> localeInsideTheTurn = bindAndConsume(legacyRun);

        assertEquals("zh-CN", localeInsideTheTurn.get().toLanguageTag());
    }

    @Test
    void thePreviousThreadLocaleIsRestoredAfterTheTurn() {
        LocaleContextHolder.setLocale(Locale.FRANCE);
        AiChatRunMessage englishRun = new AiChatRunMessage(1L, 2L, 3L, 4L,
                "hello", List.of(), null, List.of(), List.of(), false, "en-US");

        AtomicReference<Locale> localeInsideTheTurn = bindAndConsume(englishRun);

        assertEquals("en-US", localeInsideTheTurn.get().toLanguageTag());
        assertEquals("fr", LocaleContextHolder.getLocale().getLanguage(),
                "the pooled thread must go back to its pre-turn context");
        assertNotEquals(Locale.FRANCE, Locale.forLanguageTag(localeInsideTheTurn.get().toLanguageTag()));
    }

    /** Runs the listener with the turn executed through the mocked consume door. */
    private AtomicReference<Locale> bindAndConsume(AiChatRunMessage message) {
        AtomicReference<Locale> localeInsideTheTurn = new AtomicReference<>();
        when(idempotentRunner.run(eq(message), anyString())).thenAnswer(call -> {
            localeInsideTheTurn.set(LocaleContextHolder.getLocale());
            return "executed";
        });
        when(consumeSupport.consumeOnce(anyString(), anyString(), any(), anyLong()))
                .thenAnswer(call -> {
                    Supplier<?> onceCall = call.getArgument(2);
                    onceCall.get();
                    return null;
                });
        consumer.onMessage(message);
        return localeInsideTheTurn;
    }
}
