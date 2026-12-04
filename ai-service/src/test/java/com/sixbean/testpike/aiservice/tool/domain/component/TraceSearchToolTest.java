package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.trace.infrastructure.remote.TraceSearchHitView;
import com.sixbean.testpike.aiservice.trace.infrastructure.remote.TraceSearchReply;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behavior of the read-only process trace search tool: the model-visible
 * schema carries no project/account field, the run context supplies both,
 * previews and anchors reach the model, and a door outage degrades to a
 * readable refusal instead of breaking the dialog chain.
 */
class TraceSearchToolTest {

    private static final long PROJECT_ID = 3L;
    private static final long ACTOR_ID = 7L;
    private static final Long TASK_ID = 42L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CoreGateway gateway = mock(CoreGateway.class);

    private TraceSearchTool tool() {
        return new TraceSearchTool(gateway, MAPPER, java.util.Optional.empty());
    }

    @Test
    void schemaExposesFiltersOnlyAndRequiresKeyword() {
        TraceSearchTool tool = tool();
        var function = tool.toolDef().function();
        assertEquals(TraceSearchTool.NAME, function.name());
        String schema = function.parameters().toString();
        assertFalse(schema.contains("projectId"), "project must not be model-supplied");
        assertFalse(schema.contains("operatorId"), "account must not be model-supplied");
        assertTrue(schema.contains("keyword"));
        assertTrue(schema.contains("caseId"));
        assertTrue(schema.contains("days"));
        assertEquals(1, function.parameters().path("required").size());
        assertEquals("keyword", function.parameters().path("required").get(0).asText());
    }

    @Test
    void runContextScopeAndFiltersReachTheDoor() {
        when(gateway.searchTrace(PROJECT_ID, ACTOR_ID, "exec", "timeout", 11L, 3, 20))
                .thenReturn(new TraceSearchReply(List.of(), "Searched project 3"));
        ToolCallOutcome outcome = tool().execute(
                "{\"source\":\"exec\",\"keyword\":\"timeout\",\"caseId\":11,\"days\":3,\"limit\":20}",
                PROJECT_ID, ACTOR_ID, TASK_ID);
        assertTrue(outcome.success());
        verify(gateway).searchTrace(PROJECT_ID, ACTOR_ID, "exec", "timeout", 11L, 3, 20);
    }

    @Test
    void defaultWindowAppliesWhenDaysAbsent() {
        when(gateway.searchTrace(eq(PROJECT_ID), eq(ACTOR_ID), isNull(), eq("pay"), isNull(),
                eq(7), isNull())).thenReturn(new TraceSearchReply(List.of(), "note"));
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"pay\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertTrue(outcome.success());
        verify(gateway).searchTrace(PROJECT_ID, ACTOR_ID, null, "pay", null, 7, null);
    }

    @Test
    void daysAreClampedToTheDoorRange() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(new TraceSearchReply(List.of(), "note"));
        tool().execute("{\"keyword\":\"a\",\"days\":999}", PROJECT_ID, ACTOR_ID, TASK_ID);
        verify(gateway).searchTrace(PROJECT_ID, ACTOR_ID, null, "a", null, 30, null);
    }

    @Test
    void unknownSourceIsRefusedBeforeAnyDoorHop() {
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"a\",\"source\":\"files\"}",
                PROJECT_ID, ACTOR_ID, TASK_ID);
        assertFalse(outcome.success());
        assertTrue(outcome.content().contains("exec, chat or all"));
        verify(gateway, never()).searchTrace(anyLong(), anyLong(), any(), any(), any(), any(),
                any());
    }

    @Test
    void malformedArgumentsAreRefusedWithTheNextStep() {
        ToolCallOutcome outcome = tool().execute("not-json", PROJECT_ID, ACTOR_ID, TASK_ID);
        assertFalse(outcome.success());
        assertTrue(outcome.content().contains("keyword"));
    }

    @Test
    void everyHitCarriesPreviewReferenceAndAnchor() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(new TraceSearchReply(List.of(
                        new TraceSearchHitView("exec", 9L, 41L, "exec-task:41:step:3",
                                "task 41 step 3", "click on pay failed", "/execution?tab=process",
                                "2026-11-30T10:00:00"),
                        new TraceSearchHitView("chat", 5L, 88L, "chat-frame:88:5",
                                "session 88 frame 5", "assistant asked for rate", "/ai/chat?session=88",
                                "2026-11-30T11:00:00")), "Searched project 3"));
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"pay\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertTrue(outcome.success());
        String content = outcome.content();
        assertTrue(content.startsWith("Searched project 3"));
        assertTrue(content.contains("exec-task:41:step:3"));
        assertTrue(content.contains("open: /execution?tab=process"));
        assertTrue(content.contains("chat-frame:88:5"));
        assertTrue(content.contains("open: /ai/chat?session=88"));
        assertTrue(content.indexOf("exec-task:41:step:3") < content.indexOf("chat-frame:88:5"),
                "door order (newest first) must be preserved");
        assertTrue(content.contains("Previews are the first characters only"));
    }

    @Test
    void emptyResultKeepsTheHonestyNoteAndSuggestsAWiderLook() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(new TraceSearchReply(null, "Searched project 3. No matching records"));
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"nothing\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertTrue(outcome.success());
        assertTrue(outcome.content().contains("No matching records"));
        assertTrue(outcome.content().contains("Widen the look-back window"));
    }

    @Test
    void doorOutageDegradesToReadableRefusal() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("connection refused"));
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"a\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertFalse(outcome.success());
        assertTrue(outcome.content().contains("temporarily unavailable"));
        assertTrue(outcome.content().contains("retry"));
    }

    @Test
    void doorRefusalNamesTheReasonAndTheWayOut() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenThrow(new ServiceException("project scope is not reachable"));
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"a\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertFalse(outcome.success());
        assertTrue(outcome.content().contains("project scope is not reachable"));
        assertTrue(outcome.content().contains("call trace.search again"));
    }

    @Test
    void missingAnswerObjectIsAFailureNotAnEmptySuccess() {
        when(gateway.searchTrace(anyLong(), anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(null);
        ToolCallOutcome outcome = tool().execute("{\"keyword\":\"a\"}", PROJECT_ID, ACTOR_ID,
                TASK_ID);
        assertFalse(outcome.success());
        assertTrue(outcome.content().contains("did not complete"));
    }
}
