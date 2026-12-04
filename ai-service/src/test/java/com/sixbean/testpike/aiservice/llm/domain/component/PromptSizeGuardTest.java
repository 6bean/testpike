package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PromptSizeGuardTest {

    private final TokenCounter counter = new TokenCounter();
    private final PromptSizeGuard guard = new PromptSizeGuard(counter);

    private static List<ChatMessage> messages(int zhChars) {
        return List.of(new ChatMessage("system", "You are an assistant"),
                new ChatMessage("user", "字".repeat(zhChars))); // no-cjk-keep: cjk corpus is the measurement subject of the token estimate under test
    }

    
    @Test
    void withinLimitPassesThrough() {
        List<ChatMessage> msgs = messages(100); // ~75 tokens + 4
        PromptSizeGuard.Verdict v = guard.check(msgs, 512, true);
        assertEquals(PromptSizeGuard.Decision.PASS, v.decision());
        assertTrue(v.estTokens() > 0 && v.estTokens() <= 512);
    }

    
    @Test
    void decisionFlipsOnBothSidesOfBoundary() {
        List<ChatMessage> atLimit = messages(1000); // 750+4 tokens
        int est = guard.estimate(atLimit);
        PromptSizeGuard.Verdict pass = guard.check(atLimit, est, true);
        assertEquals(PromptSizeGuard.Decision.PASS, pass.decision());
        PromptSizeGuard.Verdict over = guard.check(messages(1002), est, true);
        assertEquals(PromptSizeGuard.Decision.COMPRESS, over.decision());
    }

    
    @Test
    void overLimitChunkedChainDecidesCompressWithoutThrow() {
        PromptSizeGuard.Verdict v = guard.check(messages(400000), 1024, true);
        assertEquals(PromptSizeGuard.Decision.COMPRESS, v.decision());
    }

    
    @Test
    void overLimitNonChunkedFailFastCarriesNumbers() {
        List<ChatMessage> msgs = messages(400000);
        int estBefore = guard.estimate(msgs);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.check(msgs, 1024, false));
        assertEquals(com.sixbean.testpike.common.exception.BizErrorCode.AI_PROMPT_TOO_LARGE, ex.getCode());
        assertTrue(ex.getMessage().contains("提示词超出模型上限"), ex.getMessage()); // no-cjk-keep: matches the chinese ServiceException literal emitted by PromptSizeGuard, its englishization rides the java main family segment
        assertTrue(ex.getMessage().contains(String.valueOf(estBefore)),
                "error message carries the actual token count: " + ex.getMessage());
        assertTrue(ex.getMessage().contains(String.valueOf(1024)),
                "error message carries the budget limit: " + ex.getMessage());
        assertEquals(estBefore, guard.estimate(msgs));
    }

    
    @Test
    void effectiveLimitPicksSmallerBudget() {
        assertEquals(1024, PromptSizeGuard.effectiveLimit(5000, 1024));
        assertEquals(5000, PromptSizeGuard.effectiveLimit(5000, 1048576));
        assertEquals(5000, PromptSizeGuard.effectiveLimit(5000, null));
    }

    
    @Test
    void nullModelLimitUsesDocumentBudgetOnly() {
        PromptSizeGuard.Verdict v = guard.check(messages(400000), 1024, true, null);
        assertEquals(PromptSizeGuard.Decision.COMPRESS, v.decision());
    }

    
    @Test
    void estimateUsesJTokkitNotConstantHeuristic() {
        List<ChatMessage> msgs = messages(1000);
        int exact = counter.countTexts(List.of("You are an assistant", "字".repeat(1000))); // no-cjk-keep: same cjk fixture as messages(), the count being compared is over cjk text
        assertEquals(exact, guard.estimate(msgs));
        long constantStyle = Math.round(msgs.get(1).content().length() * 512.0 / 480);
        assertTrue(counter.countTexts(List.of(msgs.get(1).content())) < constantStyle,
                "the constant heuristic must overestimate cjk text");
    }
}
