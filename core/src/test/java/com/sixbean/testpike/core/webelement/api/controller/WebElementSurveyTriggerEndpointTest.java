package com.sixbean.testpike.core.webelement.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.ExploreRunMessage;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.webelement.api.dto.SurveyResultView;
import com.sixbean.testpike.core.webelement.api.dto.SurveyTriggerInput;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyCollector;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyDispatch;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import com.sixbean.testpike.core.events.domain.component.AiTaskEventTrimSweeper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Manual survey door contract (WE-S4 segment P4): the thin controller resolves
 * the operator from X-Operator-Id only, forwards (operator, project, url) to
 * the shared {@link WebElementSurveyDispatch} (no second INSERT path), opens
 * one web-element-survey process-stream event so the tail drawer can replay
 * "who triggered which page survey", and honestly refuses a blank url instead
 * of dispatching a session that could never collect anything.
 */
class WebElementSurveyTriggerEndpointTest {

    private final WebElementService service = mock(WebElementService.class);
    private final com.sixbean.testpike.core.webelement.domain.component.WebElementEvidenceGrantQuery grantQuery =
            mock(com.sixbean.testpike.core.webelement.domain.component.WebElementEvidenceGrantQuery.class);
    private final com.sixbean.testpike.core.webelement.domain.component.StepHealEvidenceQuery healQuery =
            mock(com.sixbean.testpike.core.webelement.domain.component.StepHealEvidenceQuery.class);
    private final WebElementSurveyDispatch dispatch = mock(WebElementSurveyDispatch.class);
    private final TaskEventWriter events = mock(TaskEventWriter.class);
    private final AiGenPublisher aiGenPublisher = mock(AiGenPublisher.class);
    private final com.sixbean.testpike.core.webelement.domain.service.WebElementCensusMigrationService
            ledgerPosting = mock(
                    com.sixbean.testpike.core.webelement.domain.service.WebElementCensusMigrationService.class);
    private final com.sixbean.testpike.core.webelement.domain.service.WebElementCensusScriptMigrationService
            scriptRefPosting = mock(
                    com.sixbean.testpike.core.webelement.domain.service.WebElementCensusScriptMigrationService.class);
    private final com.sixbean.testpike.core.config.domain.component.SystemConfigReader configReader =
            mock(com.sixbean.testpike.core.config.domain.component.SystemConfigReader.class);

    private WebElementInternalController controller;

    @BeforeEach
    void wireControllerAndOperator() {
        // The envelope component is real: the door is the contract under test
        // (shape judging + forwarding), only the install-config reader is a
        // stub answering its own declared default.
        when(configReader.getPositiveLong(anyString(), anyLong()))
                .thenAnswer(call -> call.getArgument(1));
        controller = new WebElementInternalController(service, grantQuery, healQuery, dispatch,
                new com.sixbean.testpike.core.webelement.domain.component.SurveyRequestEnvelope(configReader),
                events, aiGenPublisher, ledgerPosting, scriptRefPosting,
                mock(com.sixbean.testpike.core.explore.domain.service.ExploreService.class),
                mock(com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader.class),
                mock(com.sixbean.testpike.core.webelement.domain.service.WebElementRetentionService.class),
                mock(com.sixbean.testpike.core.webelement.domain.component.SurveySessionProbe.class),
                mock(com.sixbean.testpike.core.webelement.domain.service.SurveyProbeDraftService.class),
                mock(com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.class),
                mock(com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery.class),
                mock(com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OperatorContext.OPERATOR_ID_HEADER, "7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        // The door forwards the thread locale into the message (
        // micro-4b); pin it so the expectation is JVM-locale independent.
        localeBefore = org.springframework.context.i18n.LocaleContextHolder
                .getLocale();
        org.springframework.context.i18n.LocaleContextHolder
                .setLocale(java.util.Locale.US);
        when(dispatch.dispatch(eq(7L), eq(42L), eq("https://shop.example.com/orders"),
                any(), eq(false)))
                .thenReturn(555L);
    }

    private java.util.Locale localeBefore;

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
        org.springframework.context.i18n.LocaleContextHolder
                .setLocale(localeBefore);
    }

    @Test
    void survey_forwards_operator_project_url_and_answers_session_handle() {
        Response<SurveyResultView> resp = controller.survey(
                new SurveyTriggerInput(42L, "https://shop.example.com/orders"));

        assertEquals("0", resp.getCode());
        assertEquals(555L, resp.getData().sessionId().longValue());
        assertEquals("https://shop.example.com/orders", resp.getData().startUrl());
        verify(dispatch).dispatch(eq(7L), eq(42L), eq("https://shop.example.com/orders"),
                any(), eq(false));
        // The created session must be kicked off, not left sitting status=1:
        // same MQ hop the explore dialog door performs after create. The
        // pinned en-US thread locale must ride the message .
        verify(aiGenPublisher).publishExploreRun(new ExploreRunMessage(555L, 42L, 7L, "en-US"));
    }

    @Test
    void survey_opens_survey_process_event_carrying_session_and_url() {
        controller.survey(new SurveyTriggerInput(42L, "https://shop.example.com/orders"));

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        // R62 segment b contract: one session = one run tail, token = session id.
        verify(events).step(eq(WebElementSurveyTriggerEndpointTest.jobKind()), eq("555"),
                eq("555"), summary.capture(), anyString());
        assertTrue(summary.getValue().contains(WebElementSurveyCollector.SURVEY_GOAL_PREFIX),
                "audit summary must mark the survey intent for the tail drawer");
        assertTrue(summary.getValue().contains("https://shop.example.com/orders"),
                "audit summary must name the surveyed page");
    }

    @Test
    void survey_blank_url_refuses_without_dispatching() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.survey(new SurveyTriggerInput(42L, "   ")));
        assertEquals("webelement.survey.url_missing", refused.getMessageKey(),
                "the refusal must carry its dictionary key (the rendered sentence follows the UI language)");
        assertTrue(refused.getMessage().contains("Page URL"),
                "refusal must name the field to fill: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Start a full page survey"),
                "refusal must name the dialog the user is standing in: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Start survey"),
                "refusal must name the submit button: " + refused.getMessage());
        verify(dispatch, never()).dispatch(anyLong(), anyLong(), anyString(), any(), anyBoolean());
        verify(events, never()).step(any(), any(), any(), any(), any());
    }

    @Test
    void survey_missing_project_refuses_naming_header_and_button() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.survey(new SurveyTriggerInput(null, "https://shop.example.com/orders")));
        assertEquals("webelement.survey.project_missing", refused.getMessageKey(),
                "the refusal must carry its dictionary key (the rendered sentence follows the UI language)");
        assertTrue(refused.getMessage().contains("header"),
                "refusal must point at the header project selector: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Page element library"),
                "refusal must name the page hosting the trigger: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Survey this page"),
                "refusal must name the trigger button: " + refused.getMessage());
        verify(dispatch, never()).dispatch(anyLong(), anyLong(), anyString(), any(), anyBoolean());
    }

    @Test
    void survey_write_method_forwards_judged_envelope_and_request_confirmation() {
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Authorization", "Bearer top-secret");
        headers.put("Accept", "application/json");
        when(dispatch.dispatch(eq(7L), eq(42L), eq("https://shop.example.com/orders"),
                any(), eq(true))).thenReturn(556L);

        Response<SurveyResultView> resp = controller.survey(new SurveyTriggerInput(42L,
                "https://shop.example.com/orders", "post", headers, null, null, "none", null, true));

        ArgumentCaptor<com.sixbean.testpike.core.webelement.domain.component.SurveyRequestSnapshot>
                envelope = ArgumentCaptor.forClass(
                        com.sixbean.testpike.core.webelement.domain.component.SurveyRequestSnapshot.class);
        verify(dispatch).dispatch(eq(7L), eq(42L), eq("https://shop.example.com/orders"),
                envelope.capture(), eq(true));
        assertEquals("POST", envelope.getValue().method(),
                "the door must forward the judged method, not the raw submitted casing");
        assertEquals("POST", resp.getData().method(),
                "the acknowledgement must echo the judged method for the success feedback");
        assertFalse(envelope.getValue().maskedJson().contains("Bearer top-secret"),
                "a session-carrying header value must never reach the stored envelope");
        assertTrue(envelope.getValue().maskedJson().contains("***"),
                "masked copies must carry the mask marker: " + envelope.getValue().maskedJson());
    }

    @Test
    void survey_unsupported_method_refuses_before_dispatch() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.survey(new SurveyTriggerInput(42L,
                        "https://shop.example.com/orders", "TRACE", null, null, null, null, null, null)));
        assertEquals("webelement.survey.method_unsupported", refused.getMessageKey());
        verify(dispatch, never()).dispatch(anyLong(), anyLong(), anyString(), any(), anyBoolean());
        verify(events, never()).step(any(), any(), any(), any(), any());
    }

    @Test
    void census_ledger_drafts_door_forwards_project_anchor_and_answers_posting_counts() {
        when(ledgerPosting.postLedgerDrafts(42L))
                .thenReturn(new com.sixbean.testpike.core.webelement.api.dto.WebElementLedgerPosting(
                        7, 3, 2, 2));

        Response<com.sixbean.testpike.core.webelement.api.dto.CensusPostingView> resp =
                controller.postCensusLedgerDrafts(
                        new com.sixbean.testpike.core.webelement.api.dto.CensusPostingInput(42L));

        assertEquals("0", resp.getCode());
        assertEquals(7, resp.getData().entries());
        assertEquals(3, resp.getData().posted());
        assertEquals(2, resp.getData().alreadyPending());
        assertEquals(2, resp.getData().alreadyLedgered());
        verify(ledgerPosting).postLedgerDrafts(42L);
    }

    @Test
    void census_script_ref_drafts_door_forwards_project_anchor_and_answers_posting_counts() {
        when(scriptRefPosting.postScriptRefDrafts(42L))
                .thenReturn(new com.sixbean.testpike.core.webelement.api.dto.WebElementScriptRefPosting(
                        5, 6, 4, 1, 1));

        Response<com.sixbean.testpike.core.webelement.api.dto.CensusPostingView> resp =
                controller.postCensusScriptRefDrafts(
                        new com.sixbean.testpike.core.webelement.api.dto.CensusPostingInput(42L));

        assertEquals("0", resp.getCode());
        assertEquals(5, resp.getData().entries());
        assertEquals(6, resp.getData().scriptsScanned());
        assertEquals(4, resp.getData().posted());
        assertEquals(1, resp.getData().skippedNotLedgered());
        assertEquals(1, resp.getData().alreadyPending());
        verify(scriptRefPosting).postScriptRefDrafts(42L);
    }

    @Test
    void census_doors_refuse_without_a_project_anchor() {
        assertThrows(ServiceException.class,
                () -> controller.postCensusLedgerDrafts(
                        new com.sixbean.testpike.core.webelement.api.dto.CensusPostingInput(null)));
        assertThrows(ServiceException.class,
                () -> controller.postCensusScriptRefDrafts(
                        new com.sixbean.testpike.core.webelement.api.dto.CensusPostingInput(0L)));
        verify(ledgerPosting, never()).postLedgerDrafts(any());
        verify(scriptRefPosting, never()).postScriptRefDrafts(any());
    }

    /**
 * Process-stream kind of the survey door (R62 segment a). The row-audit
 * kind "element-ledger" (the ledger service's JOB_KIND) belongs to the
 * per-element audit stream keyed by element row id — the kickoff frame of
 * a session must never ride on it.
 */
    private static String jobKind() {
        return AiTaskEventTrimSweeper.KIND_WEB_ELEMENT_SURVEY;
    }
}
