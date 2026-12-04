package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.service.impl.MockLlmProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class LlmProviderFactoryTest {

    private LlmProviderFactory factory(LlmProperties p) {
        return new LlmProviderFactory(new MockLlmProvider("m"), p, new ObjectMapper());
    }

    @Test
    void mockProviderCurrentNameIsMock() {
        LlmProperties p = new LlmProperties();
        LlmProviderFactory factory = factory(p);
        assertEquals("mock", factory.currentProviderName());
        assertTrue(factory.isMock());
    }

    @Test
    void chatPassesThroughToCurrentProvider() {
        LlmProperties p = new LlmProperties();
        LlmProviderFactory factory = factory(p);
        var result = factory.chat(new ChatCompletionRequest("m",
                List.of(new ChatMessage("user", "generate a login case")), null, null));
        assertTrue(result.content().startsWith("[mock-generated]"));
        assertFalse(result.content().isEmpty());
    }

    @Test
    void chatForMockModeIgnoresRoutedEndpointUsesLocalStub() {
        LlmProperties p = new LlmProperties();
        p.setModel("config-model");
        LlmProviderFactory factory = factory(p);
        LlmEndpointConfig endpoint = new LlmEndpointConfig("deepseek", "deepseek-chat",
                "sk-project", "https://api.deepseek.com/v1", LlmEndpointConfig.SOURCE_PROJECT);

        var result = factory.chatFor(new ChatCompletionRequest("deepseek-chat",
                List.of(new ChatMessage("user", "generate a login case")), null, null), endpoint);
        assertTrue(result.content().startsWith("[mock-generated]"));
        assertEquals("deepseek-chat", endpoint.modelName(), "request model reflects the routing result");
    }
}
