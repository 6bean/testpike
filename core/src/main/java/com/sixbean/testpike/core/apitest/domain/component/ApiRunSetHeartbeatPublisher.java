package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Liveness of one waiting hop inside a collection run. While a hop sits with
 * the executor the collection stream would otherwise stay silent between two
 * hop frames, and the operator cannot tell "still running" from "stalled".
 * This publisher (business part, unconditional) appends at most one frame per
 * hot interval per set through the shared {@link ApiRunEventTrail} door, so
 * the collection stream keeps one wording source and one ledger anchor.
 *
 * <p>Cadence comes from the hot key {@code apitest.run.heartbeat-seconds}
 * (read fresh every round; an unreadable row falls back to the factory
 * default). The read side is a single LATERAL query: one row per set that is
 * running and has exactly the one hop in flight the sequential model allows.
 */
@Component
public class ApiRunSetHeartbeatPublisher {

    /** Hot key of the minimum gap between two heartbeat frames of one set. */
    public static final String HEARTBEAT_SECONDS_KEY = "apitest.run.heartbeat-seconds";
    public static final int HEARTBEAT_SECONDS_DEFAULT = 15;
    /** Guard rail of the hot value: below 2 s the stream would flood, above 300 s it stops informing. */
    public static final int HEARTBEAT_SECONDS_MIN = 2;
    public static final int HEARTBEAT_SECONDS_MAX = 300;

    private static final Logger log = LoggerFactory.getLogger(ApiRunSetHeartbeatPublisher.class);

    private static final String WAITING_HOPS_SQL = """
            SELECT s.id AS set_id,
                   h.hop_no AS hop_no,
                   (SELECT COUNT(*) FROM tp_apitest_run t WHERE t.run_set_id = s.id) AS total_hops,
                   EXTRACT(EPOCH FROM (now() - h.dispatched_at))::bigint AS waited_seconds,
                   (SELECT MAX(e.created_at) FROM tp_ai_task_event e
                     WHERE e.job_kind = 'apitest-run'
                       AND e.job_ref = s.id::text
                       AND e.run_token = s.id::text) AS last_frame_at
              FROM tp_apitest_run_set s
              JOIN LATERAL (
                    SELECT MIN(r.seq_no) AS hop_no, MIN(r.dispatched_at) AS dispatched_at
                      FROM tp_apitest_run r
                     WHERE r.run_set_id = s.id AND r.status = 0 AND r.dispatched_at IS NOT NULL
                   ) h ON h.hop_no IS NOT NULL
             WHERE s.status = 1
             ORDER BY s.id
            """;

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ConfigService configService;
    private final ApiRunEventTrail trail;

    public ApiRunSetHeartbeatPublisher(NamedParameterJdbcTemplate namedJdbc,
                                       ConfigService configService,
                                       ApiRunEventTrail trail) {
        this.namedJdbc = namedJdbc;
        this.configService = configService;
        this.trail = trail;
    }

    /** One round over the live sets: write a frame wherever the stream went quiet. */
    public int publishDueHeartbeats(Instant now) {
        List<WaitingHop> hops = namedJdbc.query(WAITING_HOPS_SQL, (rs, n) -> new WaitingHop(
                rs.getLong("set_id"),
                rs.getInt("hop_no"),
                rs.getInt("total_hops"),
                rs.getLong("waited_seconds"),
                rs.getTimestamp("last_frame_at")));
        int written = publishDueHeartbeats(now, hops);
        if (written > 0) {
            log.debug("API-test collection heartbeat: {} stream(s) kept alive", written);
        }
        return written;
    }

    /** Decision core over an already-read hop list (kept separate so the rule is testable). */
    public int publishDueHeartbeats(Instant now, List<WaitingHop> hops) {
        int seconds = heartbeatSeconds();
        int written = 0;
        for (WaitingHop hop : hops) {
            if (!isDue(hop.lastFrameAt(), now, seconds)) {
                continue;
            }
            trail.hopHeartbeat(hop.setId(), hop.hopNo(), hop.totalHops(), hop.waitedSeconds());
            written++;
        }
        return written;
    }

    /** Current cadence in seconds, clamped to the declared range. */
    public int heartbeatSeconds() {
        try {
            int value = Integer.parseInt(configService
                    .getValue(HEARTBEAT_SECONDS_KEY, String.valueOf(HEARTBEAT_SECONDS_DEFAULT)).strip());
            return Math.max(HEARTBEAT_SECONDS_MIN, Math.min(HEARTBEAT_SECONDS_MAX, value));
        } catch (RuntimeException drift) {
            return HEARTBEAT_SECONDS_DEFAULT;
        }
    }

    /** A hop is due when no frame exists yet or the newest frame is older than the interval. */
    static boolean isDue(Timestamp lastFrameAt, Instant now, int seconds) {
        return lastFrameAt == null || !lastFrameAt.toInstant().plusSeconds(seconds).isAfter(now);
    }

    /** One set with its waiting hop, as the heartbeat round reads it. */
    public record WaitingHop(long setId, int hopNo, int totalHops, long waitedSeconds,
                             Timestamp lastFrameAt) {
    }
}
