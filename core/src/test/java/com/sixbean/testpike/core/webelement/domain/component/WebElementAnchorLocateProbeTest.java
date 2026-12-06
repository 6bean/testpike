package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.webelement.api.dto.WebElementAnchorInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementLocateRunView;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Locate-test dispatch: the element row owns the project and the stored
 * anchors, the ledger order goes out untouched, the per-request cap is read
 * fresh and clamped, and every refusal names the row plus the fix path before
 * anything is filed with the executor.
 */
class WebElementAnchorLocateProbeTest {

    private static final String PAGE = "https://shop.example.com/checkout";

    private final ObjectMapper mapper = new ObjectMapper();
    private final WebElementService elements = mock(WebElementService.class);
    private final ExecTaskService execTasks = mock(ExecTaskService.class);
    private final TaskEventWriter events = mock(TaskEventWriter.class);
    private final ConfigService config = mock(ConfigService.class);
    private final WebElementAnchorLocateProbe probe =
            new WebElementAnchorLocateProbe(elements, execTasks, events, config);

    private WebElementView element(List<WebElementAnchorInput> anchors) {
        return new WebElementView(74L, 42L, "checkout button", "page|/checkout", anchors, List.of(),
                1, 0.8, 3L, 1L, 2, null, null);
    }

    private void stubReads(String cap) {
        when(elements.findById(74L)).thenReturn(element(List.of(
                new WebElementAnchorInput("css", "#pay", 0.9, "primary"),
                new WebElementAnchorInput("text", "Pay now", 0.6, null))));
        when(config.getValue(eq(WebElementAnchorLocateProbe.MAX_ANCHORS_KEY), anyString()))
                .thenReturn(cap);
        when(events.newRunToken()).thenReturn("tok-1");
        when(execTasks.createExploreAct(anyLong(), anyString())).thenReturn(9001L);
    }

    @Test
    void dispatchFilesTheLedgerAnchorsInOrderUnderTheirOwnTail() throws Exception {
        stubReads("50");

        WebElementLocateRunView run = probe.start(74L, Map.of("pageUrl", PAGE));

        assertEquals(42L, run.projectId());
        assertEquals(9001L, run.execTaskId());
        assertEquals("tok-1", run.runToken());
        assertEquals(2, run.anchorsTried());
        assertEquals(0, run.anchorsDropped());

        ArgumentCaptor<String> actionJson = ArgumentCaptor.forClass(String.class);
        verify(execTasks).createExploreAct(eq(42L), actionJson.capture());
        JsonNode envelope = mapper.readTree(actionJson.getValue());
        assertEquals("explore-act", envelope.path("kind").asText());
        assertEquals(WebElementAnchorLocateProbe.ACTION, envelope.path("action").asText());
        assertEquals(PAGE, envelope.path("url").asText());
        assertEquals("#pay", envelope.path("anchors").get(0).path("value").asText());
        assertEquals("Pay now", envelope.path("anchors").get(1).path("value").asText());
        assertEquals(50, envelope.path("arguments").path("maxAnchors").asInt());
        assertEquals("tok-1", envelope.path(WebElementAnchorLocateProbe.RUN_TOKEN_FIELD).asText());
        assertEquals(74L, envelope.path(WebElementAnchorLocateProbe.ELEMENT_ID_FIELD).asLong());

        verify(events).step(eq(WebElementAnchorLocateProbe.JOB_KIND), eq("74"), eq("tok-1"),
                anyString(), anyString());
    }

    @Test
    void unsavedEditorRowsOverrideTheStoredAnchorSet() throws Exception {
        stubReads("50");

        probe.start(74L, Map.of("pageUrl", PAGE, "loginStateName", "shop-login",
                "anchors", List.of(Map.of("type", "testid", "value", "pay-btn"))));

        ArgumentCaptor<String> actionJson = ArgumentCaptor.forClass(String.class);
        verify(execTasks).createExploreAct(eq(42L), actionJson.capture());
        JsonNode envelope = mapper.readTree(actionJson.getValue());
        assertEquals(1, envelope.path("anchors").size());
        assertEquals("testid", envelope.path("anchors").get(0).path("type").asText());
        assertEquals("shop-login", envelope.path("sessionState").path("name").asText());
    }

    @Test
    void capClipsTheTailAndReportsWhatWasNotTried() throws Exception {
        stubReads("1");

        WebElementLocateRunView run = probe.start(74L, Map.of("pageUrl", PAGE));

        assertEquals(1, run.anchorsTried());
        assertEquals(1, run.anchorsDropped());
        ArgumentCaptor<String> actionJson = ArgumentCaptor.forClass(String.class);
        verify(execTasks).createExploreAct(eq(42L), actionJson.capture());
        assertEquals(1, mapper.readTree(actionJson.getValue()).path("anchors").size());
    }

    @Test
    void outOfRangeCapIsClampedAndUnreadableCapFallsBack() {
        stubReads("9999");
        assertEquals(200, probe.maxAnchors());
        when(config.getValue(eq(WebElementAnchorLocateProbe.MAX_ANCHORS_KEY), anyString()))
                .thenReturn("not-a-number");
        assertEquals(50, probe.maxAnchors());
        when(config.getValue(eq(WebElementAnchorLocateProbe.MAX_ANCHORS_KEY), anyString()))
                .thenReturn("0");
        assertEquals(1, probe.maxAnchors());
    }

    @Test
    void missingAnchorsRefuseBeforeAnythingIsFiled() {
        when(elements.findById(74L)).thenReturn(element(List.of()));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> probe.start(74L, Map.of("pageUrl", PAGE)));

        // provenance: keyed refusal webelement.locate.anchors_missing (locale channel owns the wording)
        assertEquals("webelement.locate.anchors_missing", refused.getMessageKey());
        assertTrue(refused.getMessage().contains("#74"), refused.getMessage());
        verify(execTasks, never()).createExploreAct(anyLong(), anyString());
    }

    @Test
    void incompleteUnsavedRowNamesItsPosition() {
        when(elements.findById(74L)).thenReturn(element(List.of(
                new WebElementAnchorInput("css", "#pay", 0.9, null))));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> probe.start(74L, Map.of("pageUrl", PAGE,
                        "anchors", List.of(Map.of("type", "css", "value", " ")))));

        assertTrue(refused.getMessage().contains("第 1 条"));
        verify(execTasks, never()).createExploreAct(anyLong(), anyString());
        verify(events, never()).step(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void nonAbsolutePageAddressRefusesWithTheFixPath() {
        when(elements.findById(74L)).thenReturn(element(List.of(
                new WebElementAnchorInput("css", "#pay", 0.9, null))));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> probe.start(74L, Map.of("pageUrl", "/checkout")));

        assertTrue(refused.getMessage().contains("http://"));
        verify(execTasks, never()).createExploreAct(anyLong(), anyString());
    }
}
