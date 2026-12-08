package com.sixbean.testpike.aiservice.llm.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Follow-up-round contract for thinking-mode providers (survey root-cause triad
 * pinned at r1528): when an assistant message carries tool_calls back into the
 * next request, strict providers (deepseek via LiteLLM) answer 400 unless the
 * reasoning_content of that round travels with it. The DTO must therefore be
 * able to serialize the key, and must omit it entirely when absent so existing
 * traffic shapes stay byte-identical (zero drift).
 */
class ChatMessageReasoningCarryContractTest {

    private static final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legacyTwoArgAssistantToolCallsShapeStaysByteIdentical() throws Exception {
        ChatMessage msg = ChatMessage.assistantWithToolCalls("thinking out loud",
                List.of(new LlmToolCall("call_1", "page-snapshot", "{}")));
        String json = mapper.writeValueAsString(msg);
        assertTrue(json.contains("\"tool_calls\""), json);
        assertFalse(json.contains("reasoning_content"),
                "reasoning key must not leak when the round carried none: " + json);
    }

    @Test
    void reasoningContentIsSerializedUnderProviderKey() throws Exception {
        ChatMessage msg = ChatMessage.assistantWithToolCalls("",
                List.of(new LlmToolCall("call_1", "tap", "{\"x\":1}")), "plan: click the button");
        String json = mapper.writeValueAsString(msg);
        assertTrue(json.contains("\"reasoning_content\":\"plan: click the button\""), json);
        assertTrue(json.contains("\"tool_calls\""), json);
    }

    @Test
    void plainUserAndToolMessagesNeverLeakReasoningKey() throws Exception {
        assertFalse(mapper.writeValueAsString(ChatMessage.tool("call_1", "{}"))
                .contains("reasoning_content"));
        assertFalse(mapper.writeValueAsString(new ChatMessage("user", "hello"))
                .contains("reasoning_content"));
    }
}
