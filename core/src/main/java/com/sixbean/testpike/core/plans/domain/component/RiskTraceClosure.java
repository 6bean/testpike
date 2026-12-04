package com.sixbean.testpike.core.plans.domain.component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

/**
 * Resolves a change set into the risk-selector candidate list: every case the
 * traceability closure reaches, annotated with its shortest hop distance, its
 * historical failure rate inside the statistics window and its count of open
 * attributed defects.
 *
 * Two relation sources make up the closure. The impact ledger rows record
 * what a save invalidated downstream (consumed rows stay, they document the
 * same relation the stale mark was raised from), and the coverage matrix
 * connects a requirement to the cases that prove it. A case reached through
 * two routes keeps the shorter hop, cycles terminate through the visited set,
 * and the walk stops at the hop budget so a wide change cannot fan out to the
 * whole project.
 *
 * Honest boundary: the closure is association-based, not proof-based — a case
 * the graph never reached is not claimed to be unaffected. The recall of this
 * reach is measured by the historical-defect replay window and disclosed, per
 * the batch rule that risk selection never promises zero-miss.
 */
@Component
public class RiskTraceClosure {

    private static final int HOP_BUDGET_MAX = 6;
    private static final int STATS_WINDOW_MAX_DAYS = 365;
    private static final String OBJECT_TYPE_CASE = "case";
    private static final String OBJECT_TYPE_REQUIREMENT = "requirement";

    private final NamedParameterJdbcTemplate jdbc;

    public RiskTraceClosure(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param changedObjects objects the change diff names; null entries and an
     *                       empty list honestly resolve to an empty closure
     * @param maxHops        graph budget from a changed object to a case;
     *                       clamped to {@code 1..6}
     * @param statsWindowDays look-back for failure-rate evidence; clamped to
     *                        {@code 1..365}
     * @return candidates ordered by case id, one entry per reached case
     */
    public List<RiskSelectionCandidate> resolve(List<TraceObjectRef> changedObjects, int maxHops,
            int statsWindowDays) {
        int hops = Math.max(1, Math.min(HOP_BUDGET_MAX, maxHops));
        Map<Long, Integer> caseHops = expand(changedObjects, hops,
                this::downstreamImpacts, this::casesCoveringRequirement);
        if (caseHops.isEmpty()) {
            return List.of();
        }
        int window = Math.max(1, Math.min(STATS_WINDOW_MAX_DAYS, statsWindowDays));
        Map<Long, long[]> finishedByCase = failureEvidence(caseHops.keySet(), window);
        Map<Long, Integer> openDefects = openDefectCounts(caseHops.keySet());
        List<RiskSelectionCandidate> out = new ArrayList<>(caseHops.size());
        for (Map.Entry<Long, Integer> entry : caseHops.entrySet()) {
            long[] counts = finishedByCase.getOrDefault(entry.getKey(), new long[2]);
            double failureRate = counts[0] + counts[1] > 0
                    ? (double) counts[1] / (counts[0] + counts[1])
                    : 0.0;
            out.add(new RiskSelectionCandidate(entry.getKey(), entry.getValue(), failureRate,
                    openDefects.getOrDefault(entry.getKey(), 0)));
        }
        out.sort((a, b) -> Long.compare(a.caseId(), b.caseId()));
        return List.copyOf(out);
    }

    /**
     * Pure breadth-first reach of the closure (shortest hop per case). Kept
     * static and lookup-injected so the graph semantics are testable without a
     * database; the production lookups are the JDBC methods below.
     */
    static Map<Long, Integer> expand(Collection<TraceObjectRef> seeds, int maxHops,
            Function<TraceObjectRef, List<TraceObjectRef>> impactEdges,
            Function<Long, List<Long>> casesOfRequirement) {
        Map<Long, Integer> caseHops = new HashMap<>();
        if (seeds == null || seeds.isEmpty()) {
            return caseHops;
        }
        int hops = Math.max(1, Math.min(HOP_BUDGET_MAX, maxHops));
        Set<String> visited = new HashSet<>();
        Deque<TraceObjectRef> queue = new ArrayDeque<>();
        Map<String, Integer> distance = new HashMap<>();
        for (TraceObjectRef seed : seeds) {
            if (seed == null || seed.objectType() == null) {
                continue;
            }
            if (visited.add(seed.key())) {
                queue.add(seed);
                distance.put(seed.key(), 0);
            }
        }
        while (!queue.isEmpty()) {
            TraceObjectRef node = queue.poll();
            int d = distance.get(node.key());
            if (OBJECT_TYPE_CASE.equals(node.objectType())) {
                int hop = Math.max(1, d);
                if (hop <= hops) {
                    putShortest(caseHops, node.objectId(), hop);
                }
            }
            if (OBJECT_TYPE_REQUIREMENT.equals(node.objectType()) && d + 1 <= hops) {
                List<Long> covering = casesOfRequirement.apply(node.objectId());
                if (covering != null) {
                    for (Long caseId : covering) {
                        if (caseId != null) {
                            putShortest(caseHops, caseId, d + 1);
                        }
                    }
                }
            }
            if (d >= hops) {
                continue;
            }
            List<TraceObjectRef> downstream = impactEdges.apply(node);
            if (downstream == null) {
                continue;
            }
            for (TraceObjectRef child : downstream) {
                if (child == null || child.objectType() == null) {
                    continue;
                }
                if (visited.add(child.key())) {
                    queue.add(child);
                    distance.put(child.key(), d + 1);
                }
            }
        }
        return caseHops;
    }

    private static void putShortest(Map<Long, Integer> caseHops, long caseId, int hop) {
        caseHops.merge(caseId, hop, Math::min);
    }

    private List<TraceObjectRef> downstreamImpacts(TraceObjectRef ref) {
        Map<String, Object> params = Map.of("t", ref.objectType(), "i", ref.objectId());
        return jdbc.queryForList(
                "SELECT downstream_object_type AS obj_type, downstream_id AS obj_id"
                        + " FROM tp_linkage_impact"
                        + " WHERE upstream_object_type = :t AND upstream_object_id = :i",
                params)
                .stream()
                .map(row -> new TraceObjectRef((String) row.get("obj_type"),
                        ((Number) row.get("obj_id")).longValue()))
                .toList();
    }

    private List<Long> casesCoveringRequirement(long requirementId) {
        return jdbc.queryForList(
                "SELECT case_id FROM tp_case_requirement WHERE requirement_id = :r",
                Map.of("r", requirementId), Long.class);
    }

    /** finished-run counts per case: [passed, failed] inside the window. */
    private Map<Long, long[]> failureEvidence(Collection<Long> caseIds, int windowDays) {
        SqlParameterSource params = new MapSqlParameterSource()
                .addValue("ids", caseIds)
                .addValue("days", windowDays);
        Map<Long, long[]> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT case_id, SUM(CASE WHEN status = 3 THEN 1 ELSE 0 END) AS passed,"
                        + " SUM(CASE WHEN status = 4 THEN 1 ELSE 0 END) AS failed"
                        + " FROM tp_exec_task"
                        + " WHERE case_id IN (:ids) AND status IN (3, 4)"
                        + " AND finished_at >= now() - make_interval(days => :days)"
                        + " GROUP BY case_id", params)) {
            out.put(((Number) row.get("case_id")).longValue(),
                    new long[] {number(row.get("passed")), number(row.get("failed"))});
        }
        return out;
    }

    /** open-attributed defect counts (statuses 1 new / 2 fixing / 4 verifying / 6 reopened). */
    private Map<Long, Integer> openDefectCounts(Collection<Long> caseIds) {
        Map<Long, Integer> out = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT case_id, count(*) AS open_count FROM tp_defect"
                        + " WHERE case_id IN (:ids) AND status IN (1, 2, 4, 6)"
                        + " GROUP BY case_id",
                Map.of("ids", caseIds))) {
            out.put(((Number) row.get("case_id")).longValue(), (int) number(row.get("open_count")));
        }
        return out;
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
