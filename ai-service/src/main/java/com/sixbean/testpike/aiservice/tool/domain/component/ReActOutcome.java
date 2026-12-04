package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;

import java.util.List;


public record ReActOutcome(
        LlmChatResult result,
        List<ChatMessage> messages,
        int rounds,
        int dispatched,
        int rejected,
        boolean limitReached,
        com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig activeEndpoint,
        ClarifyAsk ask) {

    /**
     * Outcome of a run that produced no card. Existing callers keep their
     * exact shape — one constructor, no null-argument drift at call sites.
     */
    public ReActOutcome(LlmChatResult result, List<ChatMessage> messages, int rounds,
                        int dispatched, int rejected, boolean limitReached,
                        LlmEndpointConfig activeEndpoint) {
        this(result, messages, rounds, dispatched, rejected, limitReached, activeEndpoint, null);
    }

    /** Whether this run stopped on a clarification card rather than an answer. */
    public boolean awaitingAnswer() {
        return ask != null;
    }
}
