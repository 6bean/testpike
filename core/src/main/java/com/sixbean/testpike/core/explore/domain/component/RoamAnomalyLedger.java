package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Roam anomaly ledger : the single persisted pool for anomalies detected
 * during a roam run. Five detection channels share this one door (console,
 * network, layout, dead-link and behavior-not-in-ledger); a re-emitted signal
 * with the same dedup anchor replays to the SAME row instead of duplicating.
 * <p>Status transitions are one-way from {@code open}: {@code drafted} once a
 * defect draft was raised for it, {@code dismissed} when an operator marks it
 * noise. The defect-draft and one-click case-conversion steps consume this
 * ledger; nothing writes anomaly rows through another path (shared single source).
 */
@Component
public class RoamAnomalyLedger {

    /** The five roam detection channels — one word list for all producers. */
    public static final Set<String> CHANNELS =
            Set.of("console", "network", "layout", "dead-link", "not-in-ledger");

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public RoamAnomalyLedger(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * Record one anomaly idempotently.
     *
     * @param projectId        owning project scope
     * @param roamRunId        the running roam ledger row
     * @param exploreSessionId explore session of the walk
     * @param kind             one of the five detection channels
     * @param pageUrl          page where the anomaly surfaced
     * @param dedupKey         stable anchor for replays (defaults to kind+url)
     * @param evidence         channel payload (console text, status code, selector...)
     * @return the anomaly row id (existing row id on a duplicate replay)
     */
    public long record(long projectId, long roamRunId, long exploreSessionId,
                       String kind, String pageUrl, String dedupKey,
                       Map<String, Object> evidence) {
        String normalized = kind == null ? "" : kind.strip().toLowerCase();
        if (!CHANNELS.contains(normalized)) {
            throw RoamAnomalyRefusals.channelNotAllowed(kind);
        }
        String url = pageUrl == null ? "" : pageUrl.strip();
        if (url.isEmpty()) {
            throw RoamAnomalyRefusals.pageUrlRequired();
        }
        String anchor = (dedupKey == null || dedupKey.isBlank())
                ? normalized + "|" + url
                : dedupKey.strip();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("runId", roamRunId)
                .addValue("projectId", projectId)
                .addValue("sessionId", exploreSessionId)
                .addValue("kind", normalized)
                .addValue("url", url)
                .addValue("hash", sha256Hex(anchor))
                .addValue("evidence", writeJson(evidence));
        List<Long> inserted = jdbc.queryForList("""
                INSERT INTO tp_roam_anomaly
                        (roam_run_id, project_id, explore_session_id,
                         anomaly_kind, page_url, dedup_hash, evidence)
                VALUES (:runId, :projectId, :sessionId, :kind, :url, :hash,
                        CAST(:evidence AS JSONB))
                ON CONFLICT (explore_session_id, dedup_hash) DO NOTHING
                RETURNING id""", params, Long.class);
        if (!inserted.isEmpty()) {
            return inserted.get(0);
        }
        List<Long> existing = jdbc.queryForList("""
                SELECT id FROM tp_roam_anomaly
                 WHERE explore_session_id = :sessionId AND dedup_hash = :hash""",
                params, Long.class);
        return existing.isEmpty() ? -1L : existing.get(0);
    }

    /**
     * Total anomalies booked by one run (open and consumed alike) — the
     * honest count that travels alongside the windowed close-list answer.
     */
    public int countForRun(long roamRunId) {
        Integer total = jdbc.queryForObject(
                "SELECT count(*) FROM tp_roam_anomaly WHERE roam_run_id = :runId",
                new MapSqlParameterSource("runId", roamRunId), Integer.class);
        return total == null ? 0 : total;
    }

    /**
     * The newest {@code cap} anomalies of one run, oldest first inside the
     * window — the rows behind the close list. Consumed rows stay visible
     * so the operator knows what a previous click already handled.
     */
    public List<Map<String, Object>> listTailForRun(long roamRunId, int cap) {
        List<Map<String, Object>> newestFirst = jdbc.queryForList("""
                SELECT id, anomaly_kind, page_url, status,
                       evidence::text AS evidence, created_at
                  FROM tp_roam_anomaly
                 WHERE roam_run_id = :runId
                 ORDER BY id DESC
                 LIMIT :cap""",
                new MapSqlParameterSource("runId", roamRunId).addValue("cap", cap));
        List<Map<String, Object>> rows = new java.util.ArrayList<>(newestFirst);
        java.util.Collections.reverse(rows);
        return rows;
    }

    /** Open anomalies of one run, oldest first (the draft-step consumption order). */
    public List<Map<String, Object>> listOpen(long roamRunId) {
        return jdbc.queryForList("""
                SELECT id, anomaly_kind, page_url, evidence::text AS evidence, created_at
                  FROM tp_roam_anomaly
                 WHERE roam_run_id = :runId AND status = 'open'
                 ORDER BY id""", new MapSqlParameterSource("runId", roamRunId));
    }

    /**
     * One anomaly row of one run, for the close-loop steps (defect draft /
     * case conversion). A row that is not part of that run refuses instead of
     * silently reading another project's anomaly.
     */
    public Map<String, Object> findForRun(long roamRunId, long anomalyId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, project_id, anomaly_kind, page_url, status, evidence::text AS evidence"
                        + " FROM tp_roam_anomaly WHERE id = :anomalyId AND roam_run_id = :runId",
                new MapSqlParameterSource("anomalyId", anomalyId)
                        .addValue("runId", roamRunId));
        if (rows.isEmpty()) {
            throw RoamAnomalyRefusals.anomalyNotInRun(anomalyId, roamRunId);
        }
        return rows.get(0);
    }

    /**
     * Move one anomaly to a consumed state. Only an open row transitions;
     * a stale update reports false so the caller keeps its own state honest.
     */
    public boolean markConsumed(long anomalyId, String targetStatus) {
        if (!"drafted".equals(targetStatus) && !"dismissed".equals(targetStatus)) {
            throw RoamAnomalyRefusals.targetStatusNotAllowed(targetStatus);
        }
        int rows = jdbc.update("""
                UPDATE tp_roam_anomaly
                   SET status = :target, updated_at = now()
                 WHERE id = :id AND status = 'open'""",
                new MapSqlParameterSource("id", anomalyId).addValue("target", targetStatus));
        return rows > 0;
    }

    private String writeJson(Map<String, Object> evidence) {
        try {
            return objectMapper.writeValueAsString(
                    evidence == null ? Map.of() : evidence);
        } catch (Exception malformed) {
            return "{}";
        }
    }

    private static String sha256Hex(String anchor) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(anchor.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16))
                        .append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw RoamAnomalyRefusals.digestUnavailable();
        }
    }
}
