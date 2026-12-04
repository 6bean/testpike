package com.sixbean.testpike.core.webelement.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.webelement.api.dto.SurveyDraftView;
import com.sixbean.testpike.core.webelement.domain.component.CaseDraftPayloadAssembler;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyCollector;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Try-it failure to case draft: the session row owns the request picture
 * (frozen verb and page address), the card states the answer the operator saw,
 * an accepted answer has nothing to convert, and the filed card speaks the
 * exact shape the landing strategy consumes — never a self-applied case.
 */
class SurveyProbeDraftServiceTest {

    private static final String PAGE = "https://shop.example.com/checkout";

    private final ObjectMapper mapper = new ObjectMapper();
    private final ExploreService explore = mock(ExploreService.class);
    private final SystemDraftService drafts = mock(SystemDraftService.class);
    private final SurveyProbeDraftServiceImpl service = new SurveyProbeDraftServiceImpl(
            explore, new CaseDraftPayloadAssembler(mapper), drafts);

    private ExploreSessionView session(String goal, Long projectId, String method) {
        ExploreSessionView view = new ExploreSessionView();
        view.setId(88L);
        view.setProjectId(projectId);
        view.setGoalText(goal);
        view.setStartUrl(PAGE);
        view.setRequestMethod(method);
        return view;
    }

    @Test
    void failedTryFilesOneCaseDraftCarryingTheFrozenRequest() throws Exception {
        when(explore.get(88L)).thenReturn(session(WebElementSurveyCollector.SURVEY_GOAL_PREFIX + PAGE, 42L, "post"));
        when(drafts.postStructuredDraft(anyLong(), anyString(), anyString(), anyString(), isNull()))
                .thenReturn(901L);

        SurveyDraftView answer = service.toCaseDraft(88L, 500);

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadText = ArgumentCaptor.forClass(String.class);
        verify(drafts).postStructuredDraft(eq(42L), eq("CASE_WRITE"), summary.capture(), payloadText.capture(),
                isNull());
        assertEquals(42L, answer.projectId());
        assertEquals(901L, answer.draftId());
        assertEquals("POST", answer.method());
        assertEquals(PAGE, answer.url());
        assertTrue(summary.getValue().contains("POST"));
        assertTrue(summary.getValue().contains(PAGE));

        JsonNode body = mapper.readTree(payloadText.getValue());
        assertTrue(body.path("title").asText().contains("POST"), "title names the verb");
        assertTrue(body.path("title").asText().contains(PAGE), "title names the address");
        assertTrue(body.path("precondition").asText().contains(PAGE), "precondition names the page");
        assertTrue(body.path("precondition").asText().contains("HTTP 500"), "precondition states the answer");
        assertTrue(body.path("expectedResult").asText().contains("HTTP 2xx"), "expected result asks for success");
        assertEquals(2, body.path("steps").size());
        assertEquals(1, body.path("steps").get(0).path("stepNo").asInt());
        assertEquals(1, body.path("steps").get(1).path("isAssert").asInt());
        assertFalse(payloadText.getValue().contains("password"), "no credential canary in the card");
    }

    @Test
    void unknownAnswerStillFilesWithTheTransportWording() throws Exception {
        when(explore.get(88L)).thenReturn(session(WebElementSurveyCollector.SURVEY_GOAL_PREFIX + PAGE, 42L, null));
        when(drafts.postStructuredDraft(anyLong(), anyString(), anyString(), anyString(), isNull()))
                .thenReturn(902L);

        SurveyDraftView answer = service.toCaseDraft(88L, 0);

        ArgumentCaptor<String> payloadText = ArgumentCaptor.forClass(String.class);
        verify(drafts).postStructuredDraft(eq(42L), eq("CASE_WRITE"), anyString(), payloadText.capture(), isNull());
        assertEquals("GET", answer.method(), "legacy row without a frozen verb reads as GET");
        assertTrue(payloadText.getValue().contains(PAGE));
    }

    @Test
    void acceptedAnswerRefusesBecauseNothingFailed() {
        when(explore.get(88L)).thenReturn(session(WebElementSurveyCollector.SURVEY_GOAL_PREFIX + PAGE, 42L, "GET"));

        ServiceException refused = assertThrows(ServiceException.class, () -> service.toCaseDraft(88L, 200));

        assertTrue(refused.getMessage().contains("HTTP 200"), "refusal names the offending answer");
        assertTrue(refused.getMessage().contains(PAGE), "refusal names the address");
        verifyNoInteractions(drafts);
    }

    @Test
    void freeExploreSessionCannotBeConverted() {
        when(explore.get(88L)).thenReturn(session("free explore of the shop", 42L, "GET"));

        ServiceException refused = assertThrows(ServiceException.class, () -> service.toCaseDraft(88L, 500));

        assertTrue(refused.getMessage().contains("88"), "refusal names the session");
        verify(drafts, never()).postStructuredDraft(anyLong(), anyString(), anyString(), anyString(), any());
    }

    @Test
    void sessionWithoutProjectRefuses() {
        when(explore.get(88L)).thenReturn(session(WebElementSurveyCollector.SURVEY_GOAL_PREFIX + PAGE, null, "GET"));

        assertThrows(ServiceException.class, () -> service.toCaseDraft(88L, 500));
        verifyNoInteractions(drafts);
    }
}
