package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Storage door of tp_vision_run. Booking is fail-soft: a ledger failure logs a
 * readable line and never fails the vision run itself, because the answer is
 * still usable to the caller. Reads are plain queries so the drawer and the
 * comparison window can page without loading the whole account.
 */
@Component
public final class VisionRunLedgerStore {

    private static final Logger log = LoggerFactory.getLogger(VisionRunLedgerStore.class);

    private static final String COLUMNS =
            "id, feature, target_type, target_id, input_digest, prompt_version, model,"
                    + " status, output_json::text AS output_json, error_key, error_text,"
                    + " prompt_tokens, completion_tokens, duration_ms, created_at, finished_at";

    private static final String INSERT_SQL =
            "INSERT INTO tp_vision_run (feature, target_type, target_id, input_digest,"
                    + " prompt_version, model, status, created_at)"
                    + " VALUES (:feature, :targetType, :targetId, :inputDigest,"
                    + " :promptVersion, :model, :status, now())"
                    + " RETURNING id";

    private static final String FINISH_SQL =
            "UPDATE tp_vision_run SET status = :status, output_json = CAST(:outputJson AS jsonb),"
                    + " error_key = :errorKey, error_text = :errorText,"
                    + " prompt_tokens = :promptTokens, completion_tokens = :completionTokens,"
                    + " duration_ms = :durationMs, finished_at = now()"
                    + " WHERE id = :id AND status = 'running'";

    private static final String FIND_BY_ID_SQL =
            "SELECT " + COLUMNS + " FROM tp_vision_run WHERE id = :id";

    // A document-image ledger asked by its document id answers with every run
    // the queue drawer promises: the document-level rows plus the per-picture
    // rows booked as 'asset-<imageId>' for this document's pictures. Without
    // this branch the picture summaries would be booked but unreachable from
    // the only document-image entry point.
    private static final String LIST_SQL =
            "SELECT " + COLUMNS + " FROM tp_vision_run"
                    + " WHERE (CAST(:feature AS text) IS NULL OR feature = :feature)"
                    + " AND (CAST(:targetType AS text) IS NULL OR target_type = :targetType)"
                    + " AND (CAST(:targetId AS text) IS NULL OR target_id = :targetId"
                    + "      OR (target_type = 'document-image' AND target_id LIKE 'asset-%'"
                    + "          AND EXISTS (SELECT 1 FROM tp_document_image di"
                    + "                        WHERE di.document_id::text = CAST(:targetId AS text)"
                    + "                          AND di.id::text = substring(target_id from 7))))"
                    + " ORDER BY id DESC LIMIT :limit";

    private static final String LATEST_SAME_INPUT_SQL =
            "SELECT " + COLUMNS + " FROM tp_vision_run"
                    + " WHERE feature = :feature AND input_digest = :inputDigest"
                    + " AND status = 'succeeded'"
                    + " ORDER BY id DESC LIMIT 1";

    private static final String EXPIRE_SQL =
            "DELETE FROM tp_vision_run WHERE created_at < :cutoff";

    private static final String RUNNING_SQL =
            "SELECT count(1) FROM tp_vision_run WHERE feature = :feature"
                    + " AND target_type = :targetType AND target_id = :targetId AND status = 'running'";

    private final NamedParameterJdbcTemplate jdbc;

    public VisionRunLedgerStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Book a started run and answer its row id; a failed booking answers 0 and
     * logs, so the caller keeps going with an unbooked run.
     */
    public long start(String feature, String targetType, String targetId, String inputDigest,
                      String promptVersion, String model) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("feature", feature)
                .addValue("targetType", targetType)
                .addValue("targetId", targetId)
                .addValue("inputDigest", inputDigest)
                .addValue("promptVersion", promptVersion)
                .addValue("model", model)
                .addValue("status", VisionRunLedger.STATUS_RUNNING);
        try {
            Long id = jdbc.queryForObject(INSERT_SQL, params, Long.class);
            return id == null ? 0L : id;
        } catch (RuntimeException e) {
            log.warn("vision run booking refused feature={} target={}/{} reason={}: {};"
                            + " consequence=this run has no ledger row, the drawer will not list it",
                    feature, targetType, targetId, e.getClass().getSimpleName(), e.getMessage());
            return 0L;
        }
    }

    /** Finish a run; answers true when the running row was updated. */
    public boolean finish(long id, String status, String outputJson, String errorKey, String errorText,
                          Integer promptTokens, Integer completionTokens, Integer durationMs) {
        if (id <= 0L) {
            return false;
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", status)
                .addValue("outputJson", outputJson)
                .addValue("errorKey", errorKey)
                .addValue("errorText", errorText)
                .addValue("promptTokens", promptTokens)
                .addValue("completionTokens", completionTokens)
                .addValue("durationMs", durationMs);
        try {
            return jdbc.update(FINISH_SQL, params) == 1;
        } catch (RuntimeException e) {
            log.warn("vision run finish refused id={} reason={}: {};"
                            + " consequence=the row stays running until the retention sweep removes it",
                    id, e.getClass().getSimpleName(), e.getMessage());
            return false;
        }
    }

    /** One row by id, empty when absent. */
    public Optional<Entry> findById(long id) {
        List<Entry> rows = jdbc.query(FIND_BY_ID_SQL, Map.of("id", id), MAPPER);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** Recent rows, newest first; null filters are open. */
    public List<Entry> list(String feature, String targetType, String targetId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("feature", feature)
                .addValue("targetType", targetType)
                .addValue("targetId", targetId)
                .addValue("limit", Math.max(1, Math.min(limit, 200)));
        return jdbc.query(LIST_SQL, params, MAPPER);
    }

    /** Previous successful answer for the same input, so a re-run can be compared. */
    public Optional<Entry> latestSameInput(String feature, String inputDigest) {
        if (inputDigest == null || inputDigest.isBlank()) {
            return Optional.empty();
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("feature", feature)
                .addValue("inputDigest", inputDigest);
        List<Entry> rows = jdbc.query(LATEST_SAME_INPUT_SQL, params, MAPPER);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** True when the same target already has a live run (concurrent re-run guard). */
    public boolean hasRunning(String feature, String targetType, String targetId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("feature", feature)
                .addValue("targetType", targetType)
                .addValue("targetId", targetId);
        Integer count = jdbc.queryForObject(RUNNING_SQL, params, Integer.class);
        return count != null && count > 0;
    }

    /** Retention sweep: delete rows older than the caller-computed cutoff. */
    public int expireBefore(Instant cutoff) {
        Integer removed = jdbc.update(EXPIRE_SQL, Map.of("cutoff", Timestamp.from(cutoff)));
        return removed == null ? 0 : removed;
    }

    private static final RowMapper<Entry> MAPPER = new RowMapper<>() {
        @Override
        public Entry mapRow(ResultSet rs, int rowNum) throws SQLException {
            Timestamp createdAt = rs.getTimestamp("created_at");
            Timestamp finishedAt = rs.getTimestamp("finished_at");
            return new Entry(
                    rs.getLong("id"),
                    rs.getString("feature"),
                    rs.getString("target_type"),
                    rs.getString("target_id"),
                    rs.getString("input_digest"),
                    rs.getString("prompt_version"),
                    rs.getString("model"),
                    rs.getString("status"),
                    rs.getString("output_json"),
                    rs.getString("error_key"),
                    rs.getString("error_text"),
                    (Integer) rs.getObject("prompt_tokens"),
                    (Integer) rs.getObject("completion_tokens"),
                    (Integer) rs.getObject("duration_ms"),
                    createdAt == null ? null : createdAt.toInstant(),
                    finishedAt == null ? null : finishedAt.toInstant());
        }
    };
}
