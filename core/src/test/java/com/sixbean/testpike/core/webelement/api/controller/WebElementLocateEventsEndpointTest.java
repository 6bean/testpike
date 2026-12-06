package com.sixbean.testpike.core.webelement.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.webelement.api.dto.SurveyEventsPage;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.component.StepHealEvidenceQuery;
import com.sixbean.testpike.core.webelement.domain.component.SurveyRequestEnvelope;
import com.sixbean.testpike.core.webelement.domain.component.SurveySessionProbe;
import com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe;
import com.sixbean.testpike.core.webelement.domain.component.WebElementEvidenceGrantQuery;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyDispatch;
import com.sixbean.testpike.core.webelement.domain.service.SurveyProbeDraftService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementCensusMigrationService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementCensusScriptMigrationService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementRetentionService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Locate tail read door: the ledger page replays one locate run's per-anchor
 * frames over the shared window reader. The run is scoped by element row plus
 * the token minted at dispatch time, so two trials of the same element never
 * share a window; the projectId on the answer is resolved server-side from the
 * element row (never trusted from the client) and cursor semantics stay with
 * the shared reader (no second read chain).
 */
class WebElementLocateEventsEndpointTest {

    private WebElementInternalController controller;
    private WebElementService service;
    private TaskEventWindowReader windowReader;

    @BeforeEach
    void setUp() {
        service = mock(WebElementService.class);
        windowReader = mock(TaskEventWindowReader.class);
        controller = new WebElementInternalController(service,
                mock(WebElementEvidenceGrantQuery.class),
                mock(StepHealEvidenceQuery.class),
                mock(WebElementSurveyDispatch.class),
                mock(SurveyRequestEnvelope.class),
                mock(TaskEventWriter.class),
                mock(AiGenPublisher.class),
                mock(WebElementCensusMigrationService.class),
                mock(WebElementCensusScriptMigrationService.class),
                mock(ExploreService.class),
                windowReader,
                mock(WebElementRetentionService.class),
                mock(SurveySessionProbe.class),
                mock(SurveyProbeDraftService.class),
                mock(com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.class),
                mock(com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery.class),
                mock(WebElementAnchorLocateProbe.class));
    }

    private static WebElementView element(long id, Long projectId) {
        return new WebElementView(id, projectId, "login button", "orders/list", List.of(),
                List.of(), 1, 0.9d, 3, 1, 4, LocalDateTime.now(), LocalDateTime.now());
    }

    @Test
    void scopesTheWindowByElementAndRunTokenAndResolvesProjectFromTheRow() {
        when(service.findById(42L)).thenReturn(element(42L, 7L));
        List<TaskEventRow> frames = List.of(
                new TaskEventRow(1L, "step", "anchor 1 css hit", "{\"hit\":true}", "2026-12-04T17:00:00"));
        when(windowReader.since(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("42"), eq("tok-1"),
                eq(9L), eq(100))).thenReturn(frames);

        Response<SurveyEventsPage> response = controller.locateProcessEvents(42L, "tok-1", 9L, 100);

        assertEquals(7L, response.getData().projectId());
        assertEquals(frames, response.getData().events());
        verify(windowReader).since(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("42"),
                eq("tok-1"), eq(9L), eq(100));
    }

    @Test
    void anExpiredRunTokenAnswersAnEmptyWindowInsteadOfLeakingAnotherRun() {
        when(service.findById(42L)).thenReturn(element(42L, 7L));
        when(windowReader.since(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenReturn(List.of());

        Response<SurveyEventsPage> response = controller.locateProcessEvents(42L, "tok-old", 0L, null);

        assertEquals(7L, response.getData().projectId());
        assertTrue(response.getData().events().isEmpty());
        verify(windowReader).since(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("42"),
                eq("tok-old"), eq(0L), any());
    }

    @Test
    void anUnknownElementRefusesBeforeTheWindowIsTouched() {
        when(service.findById(9999L))
                .thenThrow(new ServiceException("元素条目不存在", BizErrorCode.NOT_FOUND));

        assertThrows(ServiceException.class,
                () -> controller.locateProcessEvents(9999L, "tok-1", 0L, null));
        verify(windowReader, never()).since(any(), any(), any(), any(Long.class), any());
    }

    /**
     * Revisit list of one element: the ledger page offers its own locate runs
     * after the fact, keyed by the same element anchor the tail reader uses.
     * The aggregation lives in the shared reader (one implementation for every
     * run-history face), so this door only forwards the anchor.
     */
    @Test
    void listsTheElementsLocateRunsThroughTheSharedReader() {
        List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow> runs = List.of(
                new com.sixbean.testpike.core.events.api.dto.TaskEventRunRow(
                        "tok-2", 6L, false, "2026-12-04T17:00:00", "2026-12-04T17:00:09"));
        when(windowReader.runs(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("42"), eq(20)))
                .thenReturn(runs);

        Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>> response =
                controller.locateRuns(42L, 20);

        assertEquals(runs, response.getData());
        verify(windowReader).runs(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("42"), eq(20));
    }
}
