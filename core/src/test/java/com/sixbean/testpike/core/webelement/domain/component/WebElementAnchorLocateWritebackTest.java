package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Locate-run tail: the ordered anchor report becomes frames of the run's own
 * process tail, failure codes arrive as sentences, a run that never reached an
 * anchor still closes with a fix path, and every other relay is untouched.
 */
class WebElementAnchorLocateWritebackTest {

    private static final String TOKEN = "tok-locate-7";
    private static final long ELEMENT_ID = 74L;

    private final ObjectMapper mapper = new ObjectMapper();
    private final TaskEventWriter events = mock(TaskEventWriter.class);
    private final WebElementAnchorLocateWriteback writeback =
            new WebElementAnchorLocateWriteback(mapper, events);

    @Test
    void orderedAnchorReportBecomesFramesOfItsOwnTail() {
        String detail = """
                {"viewport":"desktop-1440","anchors":[
                  {"type":"css","value":"#pay","hit":true,"candidates":1,"elapsedMs":12,"reason":"",
                   "note":"primary"},
                  {"type":"text","value":"Pay now","hit":false,"candidates":0,"elapsedMs":8,
                   "reason":"anchor_not_found"}],
                 "firstHitIndex":0,"dropped":0,"hitCount":1}
                """;
        writeback.onResultSubmitted(task("locate-anchors", TOKEN, ELEMENT_ID),
                result(timeline("explore-action", "open", detail), "pass", null));

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(events, org.mockito.Mockito.times(2)).step(
                eq(WebElementAnchorLocateProbe.JOB_KIND), eq(String.valueOf(ELEMENT_ID)),
                eq(TOKEN), summary.capture(), body.capture());
        assertTrue(summary.getAllValues().get(0).contains("#pay"), summary.getAllValues().get(0));
        assertTrue(summary.getAllValues().get(0).contains("1"),
                "first frame names the anchor position");
        assertTrue(summary.getAllValues().get(1).contains("Pay now"),
                summary.getAllValues().get(1));
        assertFalse(body.getAllValues().get(1).isBlank(),
                "a miss always carries a sentence, never an empty body");
        assertEquals(t("locate.reason.anchor_not_found"), body.getAllValues().get(1),
                "the miss frame reuses the one reason sentence for that code");

        verify(events).terminal(eq(WebElementAnchorLocateProbe.JOB_KIND),
                eq(String.valueOf(ELEMENT_ID)), eq(TOKEN),
                eq(t("locate.end.title", 2, 1)),
                eq(t("locate.end.detail", 2, 1, 0)));
    }

    @Test
    void anchorOrderInTheTailFollowsTheExecutorReport() {
        String detail = """
                {"anchors":[
                  {"type":"text","value":"second","hit":false,"candidates":0,"elapsedMs":3,
                   "reason":"anchor_selector_error"},
                  {"type":"css","value":"first","hit":true,"candidates":2,"elapsedMs":5,"reason":""}],
                 "dropped":0,"hitCount":1}
                """;
        writeback.onResultSubmitted(task("locate-anchors", TOKEN, ELEMENT_ID),
                result(timeline("explore-action", "open", detail), "pass", null));

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        verify(events, org.mockito.Mockito.times(2)).step(anyString(), anyString(), anyString(),
                summary.capture(), anyString());
        assertTrue(summary.getAllValues().get(0).contains("second"), "row order is preserved");
        assertTrue(summary.getAllValues().get(1).contains("first"), "row order is preserved");
    }

    @Test
    void unknownReasonCodeStaysVisibleInTheSentence() {
        String detail = """
                {"anchors":[{"type":"css","value":"#x","hit":false,"candidates":0,"elapsedMs":1,
                 "reason":"brand_new_code"}],"dropped":0,"hitCount":0}
                """;
        writeback.onResultSubmitted(task("locate-anchors", TOKEN, ELEMENT_ID),
                result(timeline("explore-action", "open", detail), "pass", null));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(events).step(eq(WebElementAnchorLocateProbe.JOB_KIND), anyString(), eq(TOKEN),
                anyString(), body.capture());
        assertTrue(body.getValue().contains("brand_new_code"),
                "an unmapped code is shown as a code, never dropped: " + body.getValue());
    }

    @Test
    void runWithoutAnyAnchorReportStillClosesWithAFixPath() {
        writeback.onResultSubmitted(task("locate-anchors", TOKEN, ELEMENT_ID),
                result(timeline("explore-action", "open", null), "fail", "page load timeout"));

        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(events).error(eq(WebElementAnchorLocateProbe.JOB_KIND),
                eq(String.valueOf(ELEMENT_ID)), eq(TOKEN), summary.capture(), body.capture());
        assertTrue(body.getValue().contains("page load timeout"),
                "the closing frame names the observed failure: " + body.getValue());
        assertEquals(t("locate.error.detail", "page load timeout"), body.getValue(),
                "the closing frame names where to fix it, from the same bundle");
        verify(events, never()).terminal(anyString(), anyString(), anyString(), anyString(),
                anyString());
    }

    @Test
    void otherRelaysAreUntouched() {
        writeback.onResultSubmitted(task("run-steps", TOKEN, ELEMENT_ID),
                result(timeline("open", "navigate", "{\"anchors\":[]}"), "pass", null));

        verifyNoInteractions(events);
    }

    @Test
    void envelopeWithoutRunTokenIsSkipped() {
        writeback.onResultSubmitted(task("locate-anchors", "", ELEMENT_ID),
                result(timeline("explore-action", "open", "{\"anchors\":[]}"), "pass", null));

        verifyNoInteractions(events);
    }

    private ExecTaskInfo task(String action, String token, long elementId) {
        String envelope = """
                {"kind":"explore-act","target":"web","action":"%s","url":"https://shop.example.com",
                 "anchors":[{"type":"css","value":"#pay"}],"locateRunToken":"%s",
                 "locateElementId":%d}
                """.formatted(action, token, elementId);
        return new ExecTaskInfo(9001L, 42L, 0L, null, 2, "claim-1", "explore-v1", envelope,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, 3, null);
    }

    private ExecResultInput result(Object timeline, String outcome, String errorDetail) {
        return new ExecResultInput(9001L, "claim-1", outcome, null, errorDetail, timeline,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    /** The one bundle the tail renders from (same source as the frames). */
    private String t(String key, Object... args) {
        return LocaleBundleText.text(Locale.getDefault(), "locales.web-element-locate", key, args);
    }

    /** One relayed step whose detail is the JSON text the executor produced. */
    private String timeline(String action, String status, String detail) {
        String detailField = detail == null
                ? "null"
                : mapper.getNodeFactory().textNode(detail).toString();
        return """
                [{"step_no":1,"action":"%s","status":"%s","detail":%s}]
                """.formatted(action, status, detailField);
    }
}
