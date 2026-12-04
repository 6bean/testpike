package com.sixbean.testpike.aiservice.vision.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Storage door of tp_vision_material. Writes are fail-soft: a failed archive
 * logs a readable line and answers 0, because archiving is a side channel and
 * must never block the vision answer the user is waiting for.
 */
@Component
public final class VisionMaterialStore {

    private static final Logger log = LoggerFactory.getLogger(VisionMaterialStore.class);

    private static final String INSERT_SQL =
            "INSERT INTO tp_vision_material (feature, target_type, target_id, mime, digest,"
                    + " payload_bytes, stored_bytes, truncated, content_gzip, run_id, context_json,"
                    + " created_at, expires_at)"
                    + " VALUES (:feature, :targetType, :targetId, :mime, :digest,"
                    + " :payloadBytes, :storedBytes, :truncated, :contentGzip, :runId, :contextJson,"
                    + " now(), :expiresAt)"
                    + " RETURNING id";

    private static final String FIND_BY_RUN_SQL =
            "SELECT id, mime, digest, truncated, content_gzip, context_json FROM tp_vision_material"
                    + " WHERE run_id = :runId ORDER BY id";


    private static final String FIND_SQL =
            "SELECT mime, digest, truncated, content_gzip FROM tp_vision_material WHERE id = :id";

    private static final String EXPIRE_SQL =
            "DELETE FROM tp_vision_material WHERE expires_at < :cutoff";

    private static final String PRUNE_SQL =
            "DELETE FROM tp_vision_material WHERE feature = :feature AND target_type = :targetType"
                    + " AND target_id = :targetId AND id NOT IN ("
                    + " SELECT id FROM tp_vision_material WHERE feature = :feature"
                    + " AND target_type = :targetType AND target_id = :targetId"
                    + " ORDER BY id DESC LIMIT :keep)";

    private final NamedParameterJdbcTemplate jdbc;

    public VisionMaterialStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Insert one archived payload and answer its row id; a failed write answers 0. */
    public long insert(String feature, String targetType, String targetId, String mime,
                       String digest, int payloadBytes, Integer storedBytes, boolean truncated,
                       byte[] contentGzip, Instant expiresAt) {
        return insert(feature, targetType, targetId, mime, digest, payloadBytes, storedBytes,
                truncated, contentGzip, 0L, null, expiresAt);
    }

    /**
     * Insert one archived payload tied to its ledger row, with the face input
     * context that a re-run needs; a failed write answers 0.
     */
    public long insert(String feature, String targetType, String targetId, String mime,
                       String digest, int payloadBytes, Integer storedBytes, boolean truncated,
                       byte[] contentGzip, long runId, String contextJson, Instant expiresAt) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("feature", feature)
                .addValue("targetType", targetType)
                .addValue("targetId", targetId)
                .addValue("mime", mime)
                .addValue("digest", digest)
                .addValue("payloadBytes", payloadBytes)
                .addValue("storedBytes", storedBytes)
                .addValue("truncated", truncated)
                .addValue("contentGzip", contentGzip)
                .addValue("runId", runId > 0L ? runId : null)
                .addValue("contextJson", contextJson)
                .addValue("expiresAt", Timestamp.from(expiresAt));
        try {
            Long id = jdbc.queryForObject(INSERT_SQL, params, Long.class);
            return id == null ? 0L : id;
        } catch (RuntimeException e) {
            log.warn("vision material archive refused feature={} target={}/{} bytes={} reason={}: {};"
                            + " consequence=this input has no archived material, a re-run will ask for"
                            + " the picture again",
                    feature, targetType, targetId, payloadBytes, e.getClass().getSimpleName(),
                    e.getMessage());
            return 0L;
        }
    }

    /** Read one archived row; empty when the row is gone or was swept by retention. */
    public Optional<ArchivedRow> find(long id) {
        if (id <= 0L) {
            return Optional.empty();
        }
        try {
            List<ArchivedRow> rows = jdbc.query(FIND_SQL, Map.of("id", id), (rs, rowNum) -> {
                byte[] gzip = rs.getBytes("content_gzip");
                return new ArchivedRow(rs.getString("mime"), rs.getString("digest"),
                        rs.getBoolean("truncated"), gzip);
            });
            return rows.stream().findFirst();
        } catch (RuntimeException e) {
            log.warn("vision material read failed id={} reason={}: {}; consequence=the caller is told"
                            + " the material is unavailable instead of receiving wrong bytes",
                    id, e.getClass().getSimpleName(), e.getMessage());
            return Optional.empty();
        }
    }

    /** Delete every row whose retention deadline has passed; answers the deleted count. */
    public int expireBefore(Instant cutoff) {
        if (cutoff == null) {
            return 0;
        }
        try {
            return jdbc.update(EXPIRE_SQL, Map.of("cutoff", Timestamp.from(cutoff)));
        } catch (RuntimeException e) {
            log.warn("vision material sweep failed cutoff={} reason={}: {}; consequence=expired"
                            + " payloads stay on disk until the next sweep", cutoff,
                    e.getClass().getSimpleName(), e.getMessage());
            return 0;
        }
    }

    /** Keep at most {@code keep} newest rows for one function target; answers the deleted count. */
    public int pruneTarget(String feature, String targetType, String targetId, int keep) {
        if (keep < 1) {
            return 0;
        }
        try {
            return jdbc.update(PRUNE_SQL, new MapSqlParameterSource()
                    .addValue("feature", feature)
                    .addValue("targetType", targetType)
                    .addValue("targetId", targetId)
                    .addValue("keep", keep));
        } catch (RuntimeException e) {
            log.warn("vision material prune failed feature={} target={}/{} keep={} reason={}: {};"
                            + " consequence=the per-target row cap is not enforced this round",
                    feature, targetType, targetId, keep, e.getClass().getSimpleName(), e.getMessage());
            return 0;
        }
    }

    /** Every payload archived for one ledger row, oldest first; empty when nothing was kept. */
    public List<RunRow> findByRun(long runId) {
        if (runId <= 0L) {
            return List.of();
        }
        try {
            return jdbc.query(FIND_BY_RUN_SQL, Map.of("runId", runId), (rs, rowNum) -> new RunRow(
                    rs.getLong("id"), rs.getString("mime"), rs.getString("digest"),
                    rs.getBoolean("truncated"), rs.getBytes("content_gzip"),
                    rs.getString("context_json")));
        } catch (RuntimeException e) {
            log.warn("vision material read by run failed run={} reason={}: {}; consequence=the"
                            + " caller is told the material is unavailable instead of receiving"
                            + " another run's pictures",
                    runId, e.getClass().getSimpleName(), e.getMessage());
            return List.of();
        }
    }

    /** One archived row as stored: gzip payload (null when truncated) plus its identity. */
    public record ArchivedRow(String mime, String digest, boolean truncated, byte[] contentGzip) {
    }

    /** One archived row of a ledger run, with the face input context it was stored with. */
    public record RunRow(long id, String mime, String digest, boolean truncated,
                         byte[] contentGzip, String contextJson) {
    }
}
