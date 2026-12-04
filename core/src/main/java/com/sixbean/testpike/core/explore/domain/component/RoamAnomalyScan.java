package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.cases.domain.component.CaseStepAnchorNormalizer;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.api.dto.ExploreStepInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Roam anomaly detection wiring (the roam detection wiring): turns each walk write-back
 * frame of a roam session into rows on the ONE anomaly door
 * {@link RoamAnomalyLedger} across the five channels.
 * <p>Channel sources are read, never re-derived:
 * <ul>
 *   <li>console — the frame's console error list as observed by the browser;</li>
 *   <li>network / dead-link — the frame's network failures already attributed
 *       executor-side by the whole-site probe guard triple
 *       (method + url + status, error type passed through untouched —
 *       no second attribution engine here, kept with the whole-site probe attribution single source);
 *       a 404/410 endpoint is booked as a dead link, other 4xx/5xx and
 *       connection failures as network;</li>
 *   <li>layout — the frame's layout issue list (overflow, overlap, blank);</li>
 *   <li>not-in-ledger — every {{ELEM:name}} reference in the step (dialect
 *       read through the shared normalizer, never a second parser) that has
 *       no live row in the project page-element ledger. A project with an
 *       empty ledger cannot be judged against a ledger, so that case is
 *       honestly skipped instead of flooding the pool.</li>
 * </ul>
 * Booking never fails the step it observes: any payload problem degrades
 * to a WARN (same posture as the page write-profile ledger).
 */
@Component
public class RoamAnomalyScan {

    private static final Logger log = LoggerFactory.getLogger(RoamAnomalyScan.class);

    /** HTTP statuses that mean "this link is dead", not merely "this call failed". */
    private static final Set<Integer> DEAD_LINK_STATUSES = Set.of(404, 410);

    private final RoamAnomalyLedger ledger;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final CaseStepAnchorNormalizer anchorNormalizer;

    public RoamAnomalyScan(RoamAnomalyLedger ledger,
                           NamedParameterJdbcTemplate jdbc,
                           ObjectMapper objectMapper,
                           CaseStepAnchorNormalizer anchorNormalizer) {
        this.ledger = ledger;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.anchorNormalizer = anchorNormalizer;
    }

    /**
     * Book the anomalies of one roam write-back frame. Resolves the owning
     * roam-run row by the explore session (dispatch created exactly one);
     * a session without a run row is not a roam walk — silent no-op.
     *
     * @return number of anomaly rows booked by this frame (replays count zero)
     */
    public int onRoamStep(ExploreSessionView session, ExploreStepInput input) {
        if (session == null || session.getProjectId() == null || input == null) {
            return 0;
        }
        try {
            List<Long> runs = jdbc.queryForList(
                    "SELECT id FROM tp_roam_run WHERE explore_session_id = :s"
                            + " ORDER BY id DESC LIMIT 1",
                    new MapSqlParameterSource("s", session.getId()), Long.class);
            if (runs.isEmpty()) {
                return 0;
            }
            return scanFrame(session.getProjectId(), runs.get(0), session.getId(),
                    input.stepAction(), input.stepResult());
        } catch (Exception detectionFailure) {
            log.warn("roam anomaly scan skipped (step fact unaffected) sessionId={}: {}",
                    session == null ? "?" : session.getId(), detectionFailure.getMessage());
            return 0;
        }
    }

    /** Decode one step frame against the five channels and book every hit. */
    public int scanFrame(long projectId, long roamRunId, long exploreSessionId,
                         String stepActionJson, String stepResultJson) {
        JsonNode args = readArguments(stepActionJson);
        if (args == null) {
            return 0;
        }
        String pageUrl = args.path("url").asText("");
        if (pageUrl.isBlank()) {
            return 0;
        }
        int before = countRows(roamRunId);
        bookConsole(projectId, roamRunId, exploreSessionId, pageUrl, args);
        bookNetwork(projectId, roamRunId, exploreSessionId, pageUrl, args);
        bookLayout(projectId, roamRunId, exploreSessionId, pageUrl, args);
        bookNotInLedger(projectId, roamRunId, exploreSessionId, pageUrl,
                stepActionJson, stepResultJson);
        // Newly created rows only: a replayed frame dedups into existing rows
        // and honestly books zero on the tail narration.
        return countRows(roamRunId) - before;
    }

    /** consoleErrors entries, accepted as plain strings or {text:...} objects. */
    private int bookConsole(long projectId, long runId, long sessionId, String pageUrl,
                            JsonNode args) {
        int booked = 0;
        for (JsonNode node : args.path("consoleErrors")) {
            String text = node.isObject() ? node.path("text").asText("") : node.asText("");
            if (text.isBlank()) {
                continue;
            }
            ledger.record(projectId, runId, sessionId, "console", pageUrl,
                    "console|" + pageUrl + "|" + text.strip(),
                    Map.of("text", text.strip()));
            booked++;
        }
        return booked;
    }

    /**
     * netFailures entries carrying the probe attribution triple. The errorType written by
     * the executor guard rides along untouched — this door splits channels
     * by status only, it never re-classifies the failure cause.
     */
    private int bookNetwork(long projectId, long runId, long sessionId, String pageUrl,
                            JsonNode args) {
        int booked = 0;
        for (JsonNode failure : args.path("netFailures")) {
            String url = failure.path("url").asText(pageUrl);
            String method = failure.path("method").asText("GET");
            String statusText = failure.path("status").asText("");
            int status = parseIntOrZero(statusText);
            if (!statusText.isEmpty() && status < 400) {
                continue; // below-400 responses are not failures by contract
            }
            if (statusText.isEmpty() && failure.path("errorType").isMissingNode()) {
                continue; // connection facts without attribution payload are not booked
            }
            String kind = DEAD_LINK_STATUSES.contains(status) ? "dead-link" : "network";
            String anchor = status == 0
                    ? kind + "|" + method + "|" + url + "|conn"
                    : kind + "|" + method + "|" + url + "|" + status;
            ledger.record(projectId, runId, sessionId, kind, pageUrl, anchor,
                    evidenceOf(failure, method, url, statusText));
            booked++;
        }
        return booked;
    }

    private static Map<String, Object> evidenceOf(JsonNode failure, String method,
                                                  String url, String statusText) {
        java.util.LinkedHashMap<String, Object> evidence = new java.util.LinkedHashMap<>();
        evidence.put("method", method);
        evidence.put("url", url);
        evidence.put("status", statusText.isEmpty() ? "连接失败" : statusText);
        if (failure.has("errorType")) {
            evidence.put("errorType", failure.path("errorType").asInt());
        }
        return evidence;
    }

    /** layoutIssues entries, accepted as plain strings or {detail:...} objects. */
    private int bookLayout(long projectId, long runId, long sessionId, String pageUrl,
                           JsonNode args) {
        int booked = 0;
        for (JsonNode node : args.path("layoutIssues")) {
            String detail = node.isObject()
                    ? node.path("detail").asText(node.toString())
                    : node.asText("");
            if (detail.isBlank()) {
                continue;
            }
            ledger.record(projectId, runId, sessionId, "layout", pageUrl,
                    "layout|" + pageUrl + "|" + detail.strip(),
                    Map.of("detail", detail.strip()));
            booked++;
        }
        return booked;
    }

    /**
     * Every element reference the step touched that no live ledger row covers.
     * The covered set is queried per project against tp_web_element (retired
     * rows do not cover); an empty project ledger skips the channel entirely
     * — there is nothing to be "not in ledger" against yet.
     */
    private int bookNotInLedger(long projectId, long runId, long sessionId, String pageUrl,
                                String stepActionJson, String stepResultJson) {
        Set<String> refs = new LinkedHashSet<>(anchorNormalizer.elementRefs(stepActionJson));
        refs.addAll(anchorNormalizer.elementRefs(stepResultJson));
        if (refs.isEmpty()) {
            return 0;
        }
        List<Long> populated = jdbc.queryForList(
                "SELECT 1 FROM tp_web_element WHERE project_id = :p LIMIT 1",
                new MapSqlParameterSource("p", projectId), Long.class);
        if (populated.isEmpty()) {
            return 0;
        }
        int booked = 0;
        for (String name : refs) {
            List<Long> covered = jdbc.queryForList(
                    "SELECT 1 FROM tp_web_element"
                            + " WHERE project_id = :p AND name = :n AND state <> 3 LIMIT 1",
                    new MapSqlParameterSource("p", projectId).addValue("n", name),
                    Long.class);
            if (covered.isEmpty()) {
                ledger.record(projectId, runId, sessionId, "not-in-ledger", pageUrl,
                        "not-in-ledger|" + name,
                        Map.of("element", name, "pageUrl", pageUrl));
                booked++;
            }
        }
        return booked;
    }

    /** arguments node of a write-back frame; null when there is nothing to read. */
    private JsonNode readArguments(String stepActionJson) {
        if (stepActionJson == null || stepActionJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(stepActionJson);
            JsonNode args = root.path("arguments");
            return args.isObject() ? args : (root.isObject() ? root : null);
        } catch (Exception malformed) {
            log.warn("roam step frame unparseable (detection skipped): {}",
                    malformed.getMessage());
            return null;
        }
    }

    private int countRows(long roamRunId) {
        Integer counted = jdbc.queryForObject(
                "SELECT count(*) FROM tp_roam_anomaly WHERE roam_run_id = :r",
                new MapSqlParameterSource("r", roamRunId), Integer.class);
        return counted == null ? 0 : counted;
    }

    private static int parseIntOrZero(String raw) {
        try {
            return Integer.parseInt(raw.strip());
        } catch (Exception malformed) {
            return 0;
        }
    }
}
