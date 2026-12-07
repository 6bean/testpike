package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Resume scan for collection runs whose next hop is held back by a wait reason
 * that can clear itself: no online executor at dispatch time, or a dispatch
 * failure. Both leave the hop pending and undispatched with the cause written on
 * the row (never log-only), so the round only has to re-drive the ledger once the
 * cause is gone — the advance pass re-checks everything else under its own row
 * lock, which keeps this scanner free of any second state machine.
 *
 * <p>Honest-idle posture: while the fleet is offline the round returns zero and
 * writes nothing (no churn, no fabricated progress); every re-drive is idempotent
 * through the advancer's dispatched_at guard, so a replayed round never sends the
 * same hop twice. The scan width is bounded by {@code run-resume-scan-cap}
 * (property, default 50) so one round can never turn into an unbounded batch.
 */
@Component
public class ApiRunSetStallResumer {

    private static final Logger log = LoggerFactory.getLogger(ApiRunSetStallResumer.class);

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ExecutorService executorService;
    private final ApiRunSetAdvancer advancer;
    private final int scanCap;

    public ApiRunSetStallResumer(NamedParameterJdbcTemplate namedJdbc,
                                 ExecutorService executorService,
                                 ApiRunSetAdvancer advancer,
                                 @Value("${testpike.apitest.run-resume-scan-cap:50}") int scanCap) {
        this.namedJdbc = namedJdbc;
        this.executorService = executorService;
        this.advancer = advancer;
        this.scanCap = scanCap;
    }

    /**
     * One resume round: re-drive every ledger whose pending hop carries a clearable
     * wait reason. Returns the number of ledgers handed to the advancer (zero when
     * the fleet is offline — the reasons then stay exactly as they are).
     */
    public int resumeClearableStalls() {
        if (!executorService.hasOnlineExecutor()) {
            return 0;
        }
        List<Long> setIds = stallCandidates();
        int resumed = 0;
        for (Long setId : setIds) {
            try {
                advancer.advance(setId);
                resumed++;
            } catch (RuntimeException e) {
                // One broken ledger must not stop the round; the next round retries,
                // and the row keeps its reason so nothing reads as silent progress.
                log.warn("run set {} resume failed, retried next round (idempotent): {}", setId, e.getMessage());
            }
        }
        if (resumed > 0) {
            log.info("run-set resume round: {} ledgers re-advanced", resumed);
        }
        return resumed;
    }

    /** Ledgers whose next hop is pending, never dispatched, and carries a wait reason. */
    private List<Long> stallCandidates() {
        return namedJdbc.query("""
                SELECT DISTINCT r.run_set_id AS setId
                  FROM tp_apitest_run r
                  JOIN tp_apitest_run_set s ON s.id = r.run_set_id
                 WHERE r.status = 0
                   AND r.dispatched_at IS NULL
                   AND s.status IN (0, 1)
                   AND (r.error_msg LIKE '%' || :executorWait || '%'
                        OR r.error_msg LIKE '%' || :dispatchFailed || '%')
                 ORDER BY 1
                 LIMIT :cap
                """, new MapSqlParameterSource()
                .addValue("executorWait", ApiRunRefusals.FINGERPRINT_EXECUTOR_WAIT)
                .addValue("dispatchFailed", ApiRunRefusals.FINGERPRINT_DISPATCH_FAILED)
                .addValue("cap", scanCap), (rs, n) -> rs.getLong(1));
    }
}
