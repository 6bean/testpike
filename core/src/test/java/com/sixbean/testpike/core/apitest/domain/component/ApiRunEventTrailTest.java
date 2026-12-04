package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.text.MessageFormat;
import java.util.List;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The API-test tail writes every frame through the shared process-event door:
 * one registered job kind, the run id as anchor, and a terminal frame that
 * carries the assertion summary and variable names while never echoing a
 * variable value (the tail is a plain read face for credentials-bearing data).
 *
 * <p>Assertions compare against the wording bundle this face ships
 * ({@code locales/api-run-tail.properties}) rather than hard-coded sentences,
 * so the test proves the composition goes through the single wording source.
 */
class ApiRunEventTrailTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ConfigService config = mock(ConfigService.class);

    private ApiRunEventTrail trail() {
        when(config.getValue(eq("ui.tail.detail-max"), anyString())).thenReturn("16384");
        return new ApiRunEventTrail(new TaskEventWriter(jdbc, config));
    }

    private static String w(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(ApiRunEventTrail.BUNDLE).getString(key);
        return args.length == 0 ? pattern : new MessageFormat(pattern).format(args);
    }

    private Object[] lastRow() {
        ArgumentCaptor<Object[]> row = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, org.mockito.Mockito.atLeastOnce()).update(anyString(), row.capture());
        List<Object[]> all = row.getAllValues();
        return all.get(all.size() - 1);
    }

    @Test
    void dispatchedFrameUsesTheRunAsJobRefAndTokenUnderTheApiTestKind() {
        trail().runDispatched(42L, 99L);

        Object[] row = lastRow();
        assertEquals(ApiRunEventTrail.JOB_KIND, row[0], "registered job kind of the run face");
        assertEquals("42", row[1], "job_ref anchors the run stream");
        assertEquals("42", row[2], "run_token equals the anchor so a replay never mixes attempts");
        assertEquals("step", row[3]);
        assertEquals(w("dispatch.summary", "42", w("dispatch.requestLabel", 99L)), row[4],
                "summary comes from the shared wording bundle");
        assertEquals(w("dispatch.detail"), row[5]);
    }

    @Test
    void collectionHopStartFrameAnchorsTheSetStreamAndCountsTheHop() {
        trail().hopStarted(501L, 2, 5, 77L);

        Object[] row = lastRow();
        assertEquals(ApiRunEventTrail.JOB_KIND, row[0], "same registered kind as a single-interface run");
        assertEquals("501", row[1], "the set id anchors the whole collection stream");
        assertEquals("501", row[2], "set stream reuses the triple shape: ref == token == set id");
        assertEquals("step", row[3]);
        assertEquals(w("set.hopStarted.summary", "501", 2, 5, w("dispatch.requestLabel", 77L)), row[4],
                "hop index and total come from the shared wording bundle");
        assertEquals(w("set.hopStarted.detail"), row[5]);
    }

    @Test
    void collectionHopSkipFrameNamesTheHopThatWasNeverSent() {
        trail().hopSkipped(501L, 3, 5, 78L);

        Object[] row = lastRow();
        assertEquals("501", row[1]);
        assertEquals("501", row[2]);
        assertEquals("step", row[3], "a suppression is an expected outcome, not an error frame");
        assertEquals(w("set.hopSkipped.summary", "501", 3, 5, w("dispatch.requestLabel", 78L)), row[4]);
        assertEquals(w("set.hopSkipped.detail"), row[5]);
    }

    @Test
    void collectionClosedFrameCountsTheTerminalAggregates() {
        trail().setClosed(501L, 3, 3, 1, 1);

        Object[] row = lastRow();
        assertEquals("501", row[1]);
        assertEquals("501", row[2]);
        assertEquals("terminal", row[3], "the close frame seals the collection stream");
        assertEquals(w("set.closed.summary", "501", w("status.3"), 3, 1, 1), row[4],
                "the set state reuses the run status words (no second vocabulary)");
        assertEquals(w("set.closed.detail"), row[5]);
    }

    @Test
    void hopHeartbeatFrameSaysTheWaitingHopIsStillAlive() {
        trail().hopHeartbeat(501L, 2, 5, 42L);

        Object[] row = lastRow();
        assertEquals("501", row[1], "heartbeats join the same collection stream anchor");
        assertEquals("501", row[2]);
        assertEquals("step", row[3], "a heartbeat is a progress note, not an end mark");
        assertEquals(w("set.hopHeartbeat.summary", "501", 2, 5, "42"), row[4],
                "hop index, total and waited seconds come from the shared wording bundle");
        assertEquals(w("set.hopHeartbeat.detail"), row[5]);
    }

    @Test
    void terminalFrameCountsAssertionsAndListsVariableNamesOnly() {
        trail().runFinished(7L, "POST /login", 2, 120L,
                "[{\"passed\":true},{\"passed\":false},{\"passed\":true}]",
                "{\"token\":\"secret-value\",\"userId\":123}");

        Object[] row = lastRow();
        String detail = String.valueOf(row[5]);
        assertEquals("terminal", row[3], "a passed run closes the stream with a terminal frame, not an error");
        assertTrue(detail.contains(w("finished.status", w("status.2"))),
                "terminal state is spelled out: " + detail);
        assertTrue(detail.contains(w("assert.counted", 3, 2)), "assertion tally: " + detail);
        assertTrue(detail.contains("token") && detail.contains("userId"),
                "variable names listed: " + detail);
        assertFalse(detail.contains("secret-value"), "variable values never enter the tail: " + detail);
        assertTrue(detail.contains("120"), "elapsed time stated: " + detail);
    }

    @Test
    void failedRunWritesAnErrorFrameWithTheExecutorReason() {
        trail().runFailed(9L, "GET /health", "connect timed out (target 192.0.2.8:8080)");

        Object[] row = lastRow();
        assertEquals("error", row[3], "a transport failure is an error-row so the window can flag it");
        assertEquals("connect timed out (target 192.0.2.8:8080)", row[5],
                "executor reason kept verbatim, never re-worded by the tail");
    }

    @Test
    void unreadableAssertBodyDegradesToAPreviewInsteadOfInventingAVerdict() {
        assertEquals(w("assert.preview", "ok"), ApiRunEventTrail.assertSummary("ok"));
        assertEquals(w("assert.none"), ApiRunEventTrail.assertSummary("[]"));
        assertEquals(w("assert.counted", 1, 1),
                ApiRunEventTrail.assertSummary("[{\"passed\":true}]"));
        assertEquals(w("status.unknown", 9), ApiRunEventTrail.statusWord(9));
    }

    @Test
    void variableNamesAreCappedAndNeverCarryValues() {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < 14; i++) {
            json.append(i == 0 ? "" : ",").append("\"v").append(i).append("\":\"val").append(i).append("\"");
        }
        json.append("}");
        List<String> names = ApiRunEventTrail.varNames(json.toString());
        assertEquals(10, names.size(), "display cap keeps one frame readable");
        assertTrue(names.contains("v0"));
        assertTrue(names.stream().noneMatch(n -> n.contains("val")), "names only: " + names);
    }

    @Test
    void twoFramesOfOneRunLandAsTwoRowsOnTheSameAnchor() {
        ApiRunEventTrail trail = trail();
        trail.runDispatched(11L, 5L);
        trail.runFinished(11L, "GET /a", 2, 30L, "[]", "{}");
        ArgumentCaptor<Object[]> rows = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(2)).update(anyString(), rows.capture());
        List<Object[]> all = rows.getAllValues();
        assertEquals("11", all.get(0)[1]);
        assertEquals("11", all.get(1)[1], "both frames share one anchor = one replayable stream");
        assertEquals("11", all.get(1)[2], "and one run token");
    }
}
