package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import org.springframework.stereotype.Component;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

/**
 * Single source of the API-test run tail vocabulary: every frame of one
 * interface run is written here through the shared process-event door
 * ({@link TaskEventWriter}), so the workspace tail, the run history list and
 * the row-level replay read one stream shape instead of each surface
 * inventing its own wording.
 *
 * <p>Anchor shape: the ledger window is keyed by {@code (job_kind, job_ref,
 * run_token)}. A run uses its own id for all three, so re-running the same
 * interface opens a fresh stream (new id) and a replay of one attempt never
 * mixes with a later one.
 *
 * <p>Wording lives in {@code locales/api-run-tail.properties}; this class only
 * composes it, so no user-facing sentence is hard-coded here.
 *
 * <p>Secret posture: contributed variables are recorded by name only. Values
 * may carry credentials (tokens, cookies) and the tail drawer is a plain read
 * face, so the ledger never receives them in any form.
 */
@Component
public class ApiRunEventTrail {

    /** Registered job kind of the API-test run face. */
    public static final String JOB_KIND = "apitest-run";

    /** Wording bundle of this face. */
    static final String BUNDLE = "locales.api-run-tail";

    /** Cap of names echoed per frame so a wide variable pool cannot flood a row. */
    private static final int VAR_NAME_MAX = 10;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final TaskEventWriter events;

    public ApiRunEventTrail(TaskEventWriter events) {
        this.events = events;
    }

    /** Ledger anchor of a run stream (job_ref == run_token == run id). */
    public static String anchor(long runId) {
        return String.valueOf(runId);
    }

    /** Dispatch accepted: the run is queued for the executor. */
    public void runDispatched(long runId, long requestId) {
        String label = text("dispatch.requestLabel", requestId);
        step(runId, text("dispatch.summary", runId, label), text("dispatch.detail"));
    }

    /** Run ended (any terminal status): state, elapsed time, assertions, variables. */
    public void runFinished(long runId, String requestLabel, int status, Long durationMs,
                            String assertDetailJson, String storedVarsJson) {
        String state = statusWord(status);
        StringBuilder detail = new StringBuilder(text("finished.status", state));
        if (durationMs != null) {
            detail.append(text("finished.elapsed", durationMs));
        }
        detail.append(text("finished.assertJoin")).append(assertSummary(assertDetailJson));
        List<String> produced = varNames(storedVarsJson);
        if (!produced.isEmpty()) {
            detail.append(text("finished.vars", String.join(text("finished.varsSeparator"), produced)));
        }
        terminal(runId, text("finished.summary", runId, state, label(requestLabel)), detail.toString());
    }

    /** Run failed at the transport level: the executor reason is kept verbatim. */
    public void runFailed(long runId, String requestLabel, String errorMsg) {
        String reason = errorMsg == null || errorMsg.isBlank()
                ? text("failed.reasonMissing") : errorMsg;
        error(runId, text("failed.summary", runId, label(requestLabel)), reason);
    }

    /**
     * Collection stream: one hop of the set was handed to the executor. The set
     * id anchors all three tuple parts, so the whole collection replays as one
     * stream while every single-interface run keeps its own (separate ids).
     */
    public void hopStarted(long runSetId, int hopNo, int totalHops, long requestId) {
        step(runSetId, text("set.hopStarted.summary", runSetId, hopNo, totalHops,
                text("dispatch.requestLabel", requestId)), text("set.hopStarted.detail"));
    }

    /** Collection stream: a hop the interruption mode suppressed was never sent. */
    public void hopSkipped(long runSetId, int hopNo, int totalHops, long requestId) {
        step(runSetId, text("set.hopSkipped.summary", runSetId, hopNo, totalHops,
                text("dispatch.requestLabel", requestId)), text("set.hopSkipped.detail"));
    }

    /** Collection stream end: the counted aggregates the set row froze. */
    public void setClosed(long runSetId, int status, int passed, int failed, int skipped) {
        terminal(runSetId, text("set.closed.summary", runSetId, statusWord(status), passed, failed, skipped),
                text("set.closed.detail"));
    }

    /**
     * Collection stream heartbeat: one hop is still sitting with the executor.
     * Written by the heartbeat publisher at most once per hot interval so a
     * long hop keeps the stream visibly alive instead of leaving a silent gap
     * between two hop frames.
     */
    public void hopHeartbeat(long runSetId, int hopNo, int totalHops, long waitedSeconds) {
        step(runSetId, text("set.hopHeartbeat.summary", anchor(runSetId), hopNo, totalHops,
                String.valueOf(waitedSeconds)), text("set.hopHeartbeat.detail"));
    }

    private void step(long runId, String summary, String detail) {
        events.step(JOB_KIND, anchor(runId), anchor(runId), summary, detail);
    }

    private void terminal(long runId, String summary, String detail) {
        events.terminal(JOB_KIND, anchor(runId), anchor(runId), summary, detail);
    }

    private void error(long runId, String summary, String detail) {
        events.error(JOB_KIND, anchor(runId), anchor(runId), summary, detail);
    }

    private static String label(String value) {
        return value == null || value.isBlank() ? text("label.missing") : value;
    }

    /** Status words of the run row: 0=queued 1=running 2=passed 3=failed 4=interrupted. */
    static String statusWord(int status) {
        String key = "status." + status;
        try {
            return text(key);
        } catch (RuntimeException unknownStatus) {
            return text("status.unknown", status);
        }
    }

    /**
     * Assertion summary of the raw assert detail. A JSON array of entries with
     * a boolean {@code passed} flag yields the counted form; anything else
     * degrades to a clipped preview instead of inventing a verdict.
     */
    static String assertSummary(String assertDetailJson) {
        if (assertDetailJson == null || assertDetailJson.isBlank()
                || "[]".equals(assertDetailJson.trim())) {
            return text("assert.none");
        }
        try {
            JsonNode root = MAPPER.readTree(assertDetailJson);
            if (root != null && root.isArray()) {
                int total = root.size();
                int passed = 0;
                boolean counted = false;
                for (JsonNode item : root) {
                    if (item.has("passed") && item.get("passed").isBoolean()) {
                        counted = true;
                        if (item.get("passed").asBoolean()) {
                            passed++;
                        }
                    }
                }
                if (counted) {
                    return text("assert.counted", total, passed);
                }
            }
        } catch (RuntimeException | java.io.IOException badJson) {
            // unreadable body is not a verdict: fall through to the preview
        }
        String raw = assertDetailJson.strip();
        String preview = raw.length() <= 120 ? raw : raw.substring(0, 120) + "…";
        return text("assert.preview", preview);
    }

    /** Names (never values) of the variables a run produced, capped for display. */
    static List<String> varNames(String storedVarsJson) {
        if (storedVarsJson == null || storedVarsJson.isBlank() || "{}".equals(storedVarsJson.trim())) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        try {
            JsonNode root = MAPPER.readTree(storedVarsJson);
            if (root != null && root.isObject()) {
                root.fieldNames().forEachRemaining(name -> {
                    if (names.size() < VAR_NAME_MAX) {
                        names.add(name);
                    }
                });
            }
        } catch (RuntimeException | java.io.IOException badJson) {
            return List.of();
        }
        return names;
    }

    private static String text(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(BUNDLE).getString(key);
        return args.length == 0 ? pattern : new MessageFormat(pattern).format(args);
    }
}
