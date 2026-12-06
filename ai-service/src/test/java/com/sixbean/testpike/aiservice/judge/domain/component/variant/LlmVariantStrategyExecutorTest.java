package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L2 face of the model-driven variant strategies: both catalog rows ride
 * the shared fallback chain (no second HTTP hop), every strategy has a
 * fail-soft ON switch keyed to its own declared config key, an honest off
 * state must name the key and the settings page instead of failing silently,
 * and a model reply that is blank or byte-identical to the source must be
 * refused instead of polluting the evaluation set.
 */
class LlmVariantStrategyExecutorTest {

    private static final String SOURCE_QUESTION = "How many login attempts trigger the lock?";
    private final VariantStrategyCatalog catalog = new VariantStrategyCatalog();
    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final LlmFallbackChain chain = mock(LlmFallbackChain.class);
    private final LlmVariantStrategyExecutor executor =
            new LlmVariantStrategyExecutor(catalog, coreGateway, chain);

    private void stubSwitch(String key, String value) {
        when(coreGateway.getSysConfig(key)).thenReturn(value);
    }

    private void stubReply(String reply) {
        when(chain.chat(any(ChatCompletionRequest.class), anyLong(), any(LlmFallbackNotice.class),
                anyBoolean()))
                .thenReturn(new LlmChatResult(reply, "stub", "stub-model", 10, 5, 20));
    }

    @Test
    void executorCoversOnlyModelDrivenCatalogRows() {
        assertTrue(executor.supports("synonym-rewrite"));
        assertTrue(executor.supports("multi-language"));
        assertFalse(executor.supports("case-variant"),
                "deterministic rows stay owned by the deterministic engine");
        assertFalse(executor.supports("no-such-strategy"));
    }

    @Test
    void missingSwitchRowShipsOnAndRidesTheSharedChain() {
        stubSwitch("ai.judge.variant.synonym-rewrite.enabled", null);
        stubReply("What is the failed-login threshold before the account locks?");

        VariantOutcome outcome = executor.expand("synonym-rewrite",
                SOURCE_QUESTION, "5 attempts", 7L, 42L);

        assertEquals("What is the failed-login threshold before the account locks?", outcome.input());
        assertEquals("5 attempts", outcome.expected(), "expected answer passes through untouched");
        assertEquals("synonym-rewrite", outcome.strategyCode());

        ArgumentCaptor<ChatCompletionRequest> captor = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chat(captor.capture(), anyLong(), any(LlmFallbackNotice.class), anyBoolean());
        String prompt = captor.getValue().messages().stream()
                .map(ChatMessage::textContent).reduce("", (a, b) -> a + "\n" + b);
        assertTrue(prompt.contains(SOURCE_QUESTION), "prompt must carry the original question");
        assertTrue(prompt.toLowerCase().contains("paraphrase")
                        || prompt.toLowerCase().contains("rewrit"),
                "prompt must carry the registered instruction for this strategy");
    }

    @Test
    void expansionHeadLeadsWithKernelClauseAndKeepsOutputRulesAsSuffix() {
        stubSwitch("ai.judge.variant.synonym-rewrite.enabled", "true");
        stubReply("What is the failed-login threshold before the account locks?");

        executor.expand("synonym-rewrite", SOURCE_QUESTION, null, 7L, 42L);

        ArgumentCaptor<ChatCompletionRequest> captor = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(chain).chat(captor.capture(), anyLong(), any(LlmFallbackNotice.class), anyBoolean());
        List<ChatMessage> messages = captor.getValue().messages();
        assertEquals(2, messages.size(), "one system head plus one user question turn");
        ChatMessage system = messages.get(0);
        assertEquals("system", system.role());
        assertTrue(system.content().startsWith(BehaviorKernelAssembly.KERNEL_CLAUSE),
                "the shared kernel clause leads the expansion head");
        assertEquals(1, BehaviorKernelAssembly.kernelClauseCount(system.content()),
                "the kernel clause rides exactly once");
        assertTrue(system.content().strip().endsWith("no markdown fences."),
                "the leg's output rules stay appended as the domain suffix");
        assertFalse(system.content().contains("Output language:"),
                "content fidelity governs this leg, so no output-language clause rides along");
        assertEquals("Original question:\n" + SOURCE_QUESTION, messages.get(1).content(),
                "the user turn carries the verbatim source question only");
    }

    @Test
    void illegalSwitchValueWarnsAndStaysOn() {
        stubSwitch("ai.judge.variant.synonym-rewrite.enabled", "maybe");
        stubReply("Paraphrased question with different wording");

        VariantOutcome outcome = executor.expand("synonym-rewrite",
                SOURCE_QUESTION, null, 7L, 42L);
        assertNotEquals(SOURCE_QUESTION, outcome.input());
    }

    @Test
    void honestOffStateRefusesNamingKeyAndSettingsPath() {
        stubSwitch("ai.judge.variant.synonym-rewrite.enabled", "false");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> executor.expand("synonym-rewrite", SOURCE_QUESTION, null, 7L, 42L));
        assertTrue(refusal.getMessage().contains("ai.judge.variant.synonym-rewrite.enabled"),
                "refusal must name the config key literally");
        assertTrue(refusal.getMessage().contains("System settings"),
                "refusal must name where to turn the switch back on");
        verify(chain, never()).chat(any(), anyLong(), any(), anyBoolean());
    }

    @Test
    void eachStrategyRidesItsOwnSwitch() {
        stubSwitch("ai.judge.variant.synonym-rewrite.enabled", "false");
        stubSwitch("ai.judge.variant.multi-language.enabled", "true");
        stubReply("Wie viele Fehlversuche sperren das Konto?");

        assertThrows(ServiceException.class,
                () -> executor.expand("synonym-rewrite", SOURCE_QUESTION, null, 7L, 42L));
        VariantOutcome translated = executor.expand("multi-language",
                SOURCE_QUESTION, "5 attempts", 7L, 42L);
        assertEquals("Wie viele Fehlversuche sperren das Konto?", translated.input());
    }

    @Test
    void blankOrUnchangedModelReplyIsRefused() {
        stubSwitch("ai.judge.variant.multi-language.enabled", "true");

        stubReply("   ");
        ServiceException blank = assertThrows(ServiceException.class,
                () -> executor.expand("multi-language", SOURCE_QUESTION, null, 7L, 42L));
        assertTrue(blank.getMessage().contains("multi-language"));

        stubReply(SOURCE_QUESTION);
        assertThrows(ServiceException.class,
                () -> executor.expand("multi-language", SOURCE_QUESTION, null, 7L, 42L));
    }

    @Test
    void unknownStrategyCodeIsRefusedWithRegisteredCodes() {
        // Unknown/deterministic codes are a caller wiring error of the strategy
        // argument: the refusal type follows the deterministic engine precedent
        // (IllegalArgumentException naming the value + valid registry path).
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> executor.expand("ghost-strategy", SOURCE_QUESTION, null, 7L, 42L));
        assertTrue(refusal.getMessage().contains("ghost-strategy"));
        assertTrue(refusal.getMessage().contains("synonym-rewrite"),
                "refusal must enumerate the registered model-driven codes");
    }
}
