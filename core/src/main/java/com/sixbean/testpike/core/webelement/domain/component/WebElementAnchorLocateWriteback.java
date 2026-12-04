package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Result-side half of the element "test locate" run: turns the executor's
 * ordered anchor report into frames of the run's own process tail.
 *
 * <p>The executor opens the page once and returns one row per anchor
 * ({@code type, value, hit, candidates, elapsedMs, reason}); this component is
 * the single place that renders those rows for the operator, so the tail of a
 * locate run answers "which anchor actually works, and why did the others
 * fail" while the run is still fresh. Failure codes stay codes on the executor
 * side and are mapped to sentences here through the same bundle the dispatch
 * half uses — no second wording source, no prose travelling over the wire.
 *
 * <p>Hook contract (same discipline as {@link WebElementAnchorStatWriteback}):
 * called at the tail of {@code ExecTaskServiceImpl.submitResult} after the
 * terminal UPDATE, in the same transaction. The relay's own idempotent early
 * return on non-RUNNING tasks makes the write single-shot per run, so no
 * separate token ledger is kept. Any failure here is logged and swallowed — a
 * tail problem must never break the result relay chain.
 *
 * <p>Discriminators come from the task envelope itself: only tasks whose
 * action is {@link WebElementAnchorLocateProbe#ACTION} carry the run token and
 * the element id, so every other relay (plain executions, surveys, API runs)
 * is untouched with zero configuration.
 */
@Component
public class WebElementAnchorLocateWriteback {

    private static final Logger log =
            LoggerFactory.getLogger(WebElementAnchorLocateWriteback.class);

    private static final String BUNDLE = "locales.web-element-locate";
    private static final String FALLBACK_KEY = "locate.fallback";

    private final ObjectMapper objectMapper;
    private final TaskEventWriter events;

    public WebElementAnchorLocateWriteback(ObjectMapper objectMapper, TaskEventWriter events) {
        this.objectMapper = objectMapper;
        this.events = events;
    }

    /** Result-relay tail hook: see class contract. Never throws. */
    public void onResultSubmitted(ExecTaskInfo task, ExecResultInput input) {
        JsonNode envelope = parse(task.actionJson());
        if (envelope == null
                || !WebElementAnchorLocateProbe.ACTION.equals(envelope.path("action").asText())) {
            return;
        }
        String token = envelope.path(WebElementAnchorLocateProbe.RUN_TOKEN_FIELD).asText("");
        long elementId = envelope.path(WebElementAnchorLocateProbe.ELEMENT_ID_FIELD).asLong(0);
        if (token.isBlank() || elementId <= 0) {
            return;
        }
        try {
            write(elementId, token, input);
        } catch (RuntimeException hookFailure) {
            log.warn("element anchor locate writeback skipped for task {}: {}",
                    task.id(), hookFailure.getMessage());
        }
    }

    private void write(long elementId, String token, ExecResultInput input) {
        String ref = String.valueOf(elementId);
        JsonNode detail = locateDetail(input.stepsTimeline());
        if (detail == null) {
            // The page may have failed before any anchor was tried: the
            // operator still gets a closing frame that names where to look.
            events.error(WebElementAnchorLocateProbe.JOB_KIND, ref, token,
                    sentence("locate.error.title"),
                    sentence("locate.error.detail", failureReason(input)));
            return;
        }
        JsonNode anchors = detail.path("anchors");
        String hitWord = sentence("locate.anchor.hit");
        String missWord = sentence("locate.anchor.miss");
        int tried = 0;
        int hits = 0;
        for (JsonNode row : anchors) {
            tried++;
            boolean hit = row.path("hit").asBoolean(false);
            hits += hit ? 1 : 0;
            events.step(WebElementAnchorLocateProbe.JOB_KIND, ref, token,
                    sentence("locate.anchor.title", tried, row.path("type").asText(""),
                            row.path("value").asText(""), hit ? hitWord : missWord),
                    anchorDetail(row, hit));
        }
        events.terminal(WebElementAnchorLocateProbe.JOB_KIND, ref, token,
                sentence("locate.end.title", tried, hits),
                sentence("locate.end.detail", tried, hits, detail.path("dropped").asInt(0)));
    }

    /** Hit rows explain themselves; misses carry the executor's stable code. */
    private String anchorDetail(JsonNode row, boolean hit) {
        int candidates = row.path("candidates").asInt(0);
        if (hit) {
            return sentence("locate.anchor.detail.hit", candidates);
        }
        String reason = row.path("reason").asText("");
        if (reason.isBlank()) {
            return sentence("locate.anchor.detail.miss", candidates);
        }
        try {
            return LocaleBundleText.text(Locale.getDefault(), BUNDLE,
                    "locate.reason." + reason);
        } catch (RuntimeException unknownCode) {
            // Unknown code: keep the code visible, never a blank sentence.
            return sentence("locate.anchor.detail.unknown", reason, candidates);
        }
    }

    /**
     * Finds this run's detail block in the relayed timeline. Shape is matched
     * on content (the object carrying the anchor report), not on step order,
     * so unrelated steps ahead of it change nothing.
     */
    private JsonNode locateDetail(Object timelineRaw) {
        JsonNode timeline = toNode(timelineRaw);
        if (timeline == null) {
            return null;
        }
        JsonNode steps = timeline.isArray() ? timeline : timeline.path("steps");
        for (JsonNode step : steps) {
            JsonNode detail = step.path("detail");
            JsonNode parsed = detail.isTextual() ? parse(detail.asText()) : detail;
            if (parsed != null && parsed.path("anchors").isArray()) {
                return parsed;
            }
        }
        return null;
    }

    private String failureReason(ExecResultInput input) {
        String detail = input.errorDetail();
        if (detail == null || detail.isBlank()) {
            return input.result();
        }
        return detail.strip();
    }

    private JsonNode toNode(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof String json) {
            return parse(json);
        }
        try {
            return objectMapper.valueToTree(raw);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception malformed) {
            return null;
        }
    }

    /**
     * Bundle lookup with a last-resort fallback: a missing key degrades to one
     * generic sentence, never to a stack trace and never to an empty frame.
     */
    private String sentence(String key, Object... args) {
        try {
            return LocaleBundleText.text(Locale.getDefault(), BUNDLE, key, args);
        } catch (RuntimeException missing) {
            try {
                return LocaleBundleText.text(Locale.getDefault(), BUNDLE, FALLBACK_KEY);
            } catch (RuntimeException alsoMissing) {
                return key;
            }
        }
    }
}
