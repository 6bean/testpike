package com.sixbean.testpike.core.linkage.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Finalizes pending impact-ledger rows whose upstream object row no longer
 * exists. Such rows can never be acted on (the panel, the urge scan and the
 * escalation all resolve the upstream row first), so they ride the ledger's
 * existing consumed terminal — status 4 + consumed_at — the same write
 * shape the consumption service uses. No second status, no second pipeline.
 * <p>Boundaries:
 * <ul>
 * <li>only kinds bound in {@link LinkageObjectTables} are swept; an unknown
 * kind is a registration question, not garbage;</li>
 * <li>the sweep is idempotent by construction (the terminal rows drop out
 * of the pending predicate), so the scheduled backstop and the synchronous
 * delete-path hook can overlap freely;</li>
 * <li>table names come from the internal binding constants, never from
 * caller input (no injection surface).</li>
 * </ul>
 */
@Component
public class LinkageImpactOrphanSweeper {

    private static final Logger log = LoggerFactory.getLogger(LinkageImpactOrphanSweeper.class);

    /** Consumed terminal of tp_linkage_impact.status (V515 semantics). */
    static final int STATUS_CONSUMED = 4;

    /** Kinds the ledger may reference; kept in sync with the ownership binding. */
    private static final Set<String> LEDGER_KINDS =
            Set.of("case", "requirement", "doc", "api_spec", "mock", "perf_scenario");

    private final NamedParameterJdbcTemplate named;

    public LinkageImpactOrphanSweeper(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Sweep every bound ledger kind against its live table. */
    public int sweepAll() {
        int total = 0;
        for (String kind : LEDGER_KINDS) {
            String table = LinkageObjectTables.tableOf(kind).orElse(null);
            if (table == null) {
                continue;
            }
            total += named.update(
                    "UPDATE tp_linkage_impact i"
                    + " SET status = :consumed, consumed_at = now()"
                    + " WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)"
                    + " AND i.upstream_object_type = :kind"
                    + " AND NOT EXISTS (SELECT 1 FROM " + table + " t WHERE t.id = i.upstream_object_id)",
                    new MapSqlParameterSource("consumed", STATUS_CONSUMED).addValue("kind", kind));
        }
        if (total > 0) {
            log.info("linkage impact orphan sweep: {} pending rows finalized for deleted upstream objects", total);
        }
        return total;
    }

    /** Sweep the impact rows of one deleted upstream object (delete-path hook). */
    public int sweepUpstream(String upstreamType, long upstreamId) {
        if (upstreamType == null || !LEDGER_KINDS.contains(upstreamType)) {
            return 0;
        }
        int swept = named.update(
                "UPDATE tp_linkage_impact i"
                + " SET status = :consumed, consumed_at = now()"
                + " WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)"
                + " AND i.upstream_object_type = :kind AND i.upstream_object_id = :uid",
                new MapSqlParameterSource("consumed", STATUS_CONSUMED)
                        .addValue("kind", upstreamType).addValue("uid", upstreamId));
        if (swept > 0) {
            log.info("linkage impact sync sweep: {} pending rows finalized for deleted {} #{}",
                    swept, upstreamType, upstreamId);
        }
        return swept;
    }
}
