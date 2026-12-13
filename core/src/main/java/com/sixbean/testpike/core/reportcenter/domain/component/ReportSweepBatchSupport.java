package com.sixbean.testpike.core.reportcenter.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.report.CaliberQuery;
import com.sixbean.testpike.common.report.CaliberService;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportView;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Grouped fetch, upsert and recipient lookup for the scheduled report sweep.
 *
 * <p>The sweep used to drive the per-project generate endpoint, so a snapshot
 * cost about fifteen statements per project and one full sweep took ~92s at
 * ~3300 active projects. This component reuses each caliber's registered SQL
 * template unchanged: the single-project key is rewritten to the lateral
 * project key, so one statement covers the whole project chunk with identical
 * semantics (same predicates, same NULL handling, same row order per bucket).
 * No caliber meaning is re-implemented here.
 */
@Component
public class ReportSweepBatchSupport {

    /** Snapshot codes assembled for every report row (single source, also read by the endpoint path). */
    public static final List<String> SNAPSHOT_CODES = List.of(
            "pass-rate", "defect-density", "req-coverage", "ai-accept-rate",
            "exec-p95", "token-cost-window", "feedback-reject-type", "fix-adopt-rate");

    /** Codes whose block carries rows instead of a single value. */
    public static final List<String> DISTRIBUTION_CODES = List.of(
            "feedback-reject-type", "compliance-framework-dist");

    public static final List<String> ASSEMBLED_CODES = assembledCodes();

    static final String KEY_UPSERT_CHUNK = "report.upsert-chunk-size";
    static final int DEFAULT_UPSERT_CHUNK = 400;
    static final String KEY_LOOKUP_CHUNK = "report.lookup-chunk-size";
    static final int DEFAULT_LOOKUP_CHUNK = 500;

    /** Rewrites the single-project key to the lateral chunk key (never the set key). */
    private static final Pattern PROJECT_PARAM = Pattern.compile(":projectId(?!s)");

    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper objectMapper;
    private final CaliberBlockRunner caliberBlockRunner;
    private final SystemConfigReader systemConfigReader;

    public ReportSweepBatchSupport(NamedParameterJdbcTemplate named,
                                   ObjectMapper objectMapper,
                                   CaliberBlockRunner caliberBlockRunner,
                                   SystemConfigReader systemConfigReader) {
        this.named = named;
        this.objectMapper = objectMapper;
        this.caliberBlockRunner = caliberBlockRunner;
        this.systemConfigReader = systemConfigReader;
    }

    private static List<String> assembledCodes() {
        List<String> codes = new ArrayList<>(SNAPSHOT_CODES);
        for (String code : DISTRIBUTION_CODES) {
            if (!codes.contains(code)) {
                codes.add(code);
            }
        }
        return List.copyOf(codes);
    }

    /** One block map per project for every assembled caliber, chunked by project count. */
    public Map<Long, Map<String, ObjectNode>> buildProjectBlocks(LocalDateTime start, LocalDateTime end,
                                                                 List<Long> projectIds) {
        Map<Long, Map<String, ObjectNode>> byProject = new LinkedHashMap<>();
        for (Long pid : projectIds) {
            byProject.put(pid, new LinkedHashMap<>());
        }
        int chunkSize = lookupChunk();
        for (int i = 0; i < projectIds.size(); i += chunkSize) {
            List<Long> chunk = projectIds.subList(i, Math.min(projectIds.size(), i + chunkSize));
            String pidsLiteral = CaliberService.projectSetParam(chunk);
            for (String code : ASSEMBLED_CODES) {
                if (DISTRIBUTION_CODES.contains(code)) {
                    Map<Long, List<Map<String, Object>>> rows = fetchDistribution(code, start, end, pidsLiteral);
                    for (Long pid : chunk) {
                        byProject.get(pid).put(code,
                                caliberBlockRunner.distributionBlockFrom(code, rows.getOrDefault(pid, List.of())));
                    }
                } else {
                    Map<Long, BigDecimal> values = fetchScalar(code, start, end, pidsLiteral);
                    for (Long pid : chunk) {
                        byProject.get(pid).put(code, caliberBlockRunner.scalarBlockFrom(code, values.get(pid)));
                    }
                }
            }
        }
        return byProject;
    }

    /** Payload JSON per project (same envelope the on-demand generate endpoint writes). */
    public Map<Long, String> projectPayloads(long reportType, LocalDateTime start, LocalDateTime end,
                                             List<Long> projectIds) {
        Map<Long, String> payloads = new LinkedHashMap<>();
        buildProjectBlocks(start, end, projectIds).forEach((pid, blocks) ->
                payloads.put(pid, envelopePayload(reportType, "project", pid, start, end, blocks)));
        return payloads;
    }

    /**
     * Envelope assembly shared by the on-demand generate endpoint and the sweep
     * (single source for the snapshot shape: report_type, scope, period, calibers,
     * registry size).
     */
    public String envelopePayload(long reportType, String scopeKind, long scopeId,
                                  LocalDateTime start, LocalDateTime end, Map<String, ObjectNode> blocksByCode) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("report_type", reportType == 1 ? "weekly" : "monthly");
        root.putObject("scope").put("type", scopeKind).put("id", scopeId);
        root.putObject("period").put("start", start.toString()).put("end", end.toString());
        ObjectNode calibers = root.putObject("calibers");
        blocksByCode.forEach(calibers::set);
        root.put("caliber_registry_size", CaliberService.listAll().size());
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new ServiceException("report payload serialization failed: retry the"
                    + " snapshot sweep from the report center page after fixing the payload",
                    BizErrorCode.INTERNAL_ERROR, e)
                    .withMessageKey("report.snapshot.payload_serialize_failed");
        }
    }

    /**
     * Chunked upsert of project snapshots with one statement per chunk. Returns the
     * stored rows keyed by project id; the row payload is read back so digests are
     * built from the same jsonb text the endpoint path reads.
     */
    public Map<Long, ReportView> batchUpsertProjectReports(long reportType, LocalDateTime start, LocalDateTime end,
                                                           Map<Long, String> payloadByProject, long operatorId) {
        Map<Long, ReportView> rows = new LinkedHashMap<>();
        List<Map.Entry<Long, String>> entries = new ArrayList<>(payloadByProject.entrySet());
        int chunkSize = Math.max(1, upsertChunk());
        for (int i = 0; i < entries.size(); i += chunkSize) {
            List<Map.Entry<Long, String>> chunk = entries.subList(i, Math.min(entries.size(), i + chunkSize));
            ArrayNode rowDocs = objectMapper.createArrayNode();
            for (Map.Entry<Long, String> entry : chunk) {
                ObjectNode doc = rowDocs.addObject();
                doc.put("scopeId", entry.getKey());
                try {
                    doc.set("payload", objectMapper.readTree(entry.getValue()));
                } catch (Exception e) {
                    throw new ServiceException("report payload serialization failed: retry"
                            + " the snapshot sweep from the report center page after fixing"
                            + " the payload", BizErrorCode.INTERNAL_ERROR, e)
                            .withMessageKey("report.snapshot.payload_serialize_failed");
                }
            }
            named.query("""
                    INSERT INTO tp_report (scope_type, scope_id, report_type, period_start,
                                           period_end, payload, generated_at, created_by)
                    SELECT 1, (r ->> 'scopeId')::bigint, :reportType, :start, :end,
                           r -> 'payload', now(), :operator
                    FROM jsonb_array_elements(CAST(:rows AS jsonb)) AS r
                    ON CONFLICT (scope_type, scope_id, report_type, period_start)
                    DO UPDATE SET payload = EXCLUDED.payload,
                                  period_end = EXCLUDED.period_end,
                                  generated_at = now(),
                                  created_by = EXCLUDED.created_by,
                                  updated_at = now()
                    RETURNING id, scope_id, payload, generated_at, created_by
                    """, new MapSqlParameterSource()
                    .addValue("reportType", reportType)
                    .addValue("start", start)
                    .addValue("end", end)
                    .addValue("operator", operatorId)
                    .addValue("rows", rowDocs.toString()),
                    (RowCallbackHandler) rs -> {
                        ReportView view = new ReportView(rs.getLong("id"), 1, rs.getLong("scope_id"),
                                (int) reportType, start, end, rs.getString("payload"),
                                rs.getTimestamp("generated_at").toLocalDateTime(), rs.getLong("created_by"));
                        rows.put(view.scopeId(), view);
                    });
        }
        return rows;
    }

    /** Project display names, chunked; missing ids stay absent for the caller's single fallback. */
    public Map<Long, String> projectNames(List<Long> projectIds) {
        Map<Long, String> names = new LinkedHashMap<>();
        for (List<Long> chunk : partition(projectIds, lookupChunk())) {
            named.query("SELECT id, name FROM tp_project WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", chunk),
                    (RowCallbackHandler) rs -> names.put(rs.getLong(1), rs.getString(2)));
        }
        return names;
    }

    /**
     * Owner-with-creator recipients per project (same set and order as
     * ProjectOwners.resolveWithCreator), two statements per chunk.
     */
    public Map<Long, LinkedHashSet<Long>> recipientsWithCreator(List<Long> projectIds) {
        Map<Long, List<Long>> ownersByProject = new LinkedHashMap<>();
        Map<Long, Long> creatorsByProject = new LinkedHashMap<>();
        for (List<Long> chunk : partition(projectIds, lookupChunk())) {
            named.query("SELECT project_id, user_id FROM tp_user_project"
                            + " WHERE role = 2 AND project_id IN (:ids) ORDER BY project_id, user_id",
                    new MapSqlParameterSource("ids", chunk),
                    (RowCallbackHandler) rs -> ownersByProject
                            .computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)));
            named.query("SELECT id, created_by FROM tp_project WHERE id IN (:ids) AND created_by IS NOT NULL",
                    new MapSqlParameterSource("ids", chunk),
                    (RowCallbackHandler) rs -> creatorsByProject.put(rs.getLong(1), rs.getLong(2)));
        }
        Map<Long, LinkedHashSet<Long>> recipients = new LinkedHashMap<>();
        for (Long pid : projectIds) {
            LinkedHashSet<Long> set = new LinkedHashSet<>();
            List<Long> ownerIds = ownersByProject.getOrDefault(pid, List.of());
            if (ownerIds.isEmpty() && creatorsByProject.containsKey(pid)) {
                set.add(creatorsByProject.get(pid));
            } else {
                set.addAll(ownerIds);
            }
            if (creatorsByProject.containsKey(pid)) {
                set.add(creatorsByProject.get(pid));
            }
            recipients.put(pid, set);
        }
        return recipients;
    }

    private Map<Long, BigDecimal> fetchScalar(String code, LocalDateTime start, LocalDateTime end, String pidsLiteral) {
        CaliberQuery query = CaliberService.resolve(code,
                caliberBlockRunner.snapshotParams(code, null, null, start, end));
        String sql = "SELECT g.pid, v.value FROM unnest(:pids::bigint[]) AS g(pid)"
                + " LEFT JOIN LATERAL (" + groupKey(query.sql()) + ") v ON true";
        MapSqlParameterSource params = new MapSqlParameterSource(query.params()).addValue("pids", pidsLiteral);
        return named.query(sql, params, (ResultSetExtractor<Map<Long, BigDecimal>>) rs -> {
            Map<Long, BigDecimal> values = new LinkedHashMap<>();
            while (rs.next()) {
                values.put(rs.getLong(1), rs.getBigDecimal(2));
            }
            return values;
        });
    }

    private Map<Long, List<Map<String, Object>>> fetchDistribution(String code, LocalDateTime start,
                                                                   LocalDateTime end, String pidsLiteral) {
        CaliberQuery query = CaliberService.resolve(code,
                caliberBlockRunner.snapshotParams(code, null, null, start, end));
        String sql = "SELECT g.pid, v.value, v.extra FROM unnest(:pids::bigint[]) AS g(pid)"
                + " LEFT JOIN LATERAL (" + groupKey(query.sql()) + ") v ON true";
        MapSqlParameterSource params = new MapSqlParameterSource(query.params()).addValue("pids", pidsLiteral);
        return named.query(sql, params,
                (ResultSetExtractor<Map<Long, List<Map<String, Object>>>>) rs -> {
                    Map<Long, List<Map<String, Object>>> rows = new LinkedHashMap<>();
                    while (rs.next()) {
                        String value = rs.getString(2);
                        String extra = rs.getString(3);
                        // A LEFT JOIN pads one (NULL, NULL) row when the inner query
                        // returns nothing for a project; a real remainder bucket row
                        // always carries its count in extra, so the pad is removable.
                        if (value == null && extra == null) {
                            continue;
                        }
                        rows.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>())
                                .add(CaliberBlockRunner.distributionRow(value, extra));
                    }
                    return rows;
                });
    }

    private static String groupKey(String sqlTemplate) {
        return PROJECT_PARAM.matcher(sqlTemplate).replaceAll("g.pid");
    }

    private int upsertChunk() {
        return systemConfigReader.getInt(KEY_UPSERT_CHUNK, DEFAULT_UPSERT_CHUNK);
    }

    private int lookupChunk() {
        return Math.max(1, systemConfigReader.getInt(KEY_LOOKUP_CHUNK, DEFAULT_LOOKUP_CHUNK));
    }

    private static <T> List<List<T>> partition(List<T> values, int size) {
        List<List<T>> chunks = new ArrayList<>();
        for (int i = 0; i < values.size(); i += Math.max(1, size)) {
            chunks.add(values.subList(i, Math.min(values.size(), i + Math.max(1, size))));
        }
        return chunks;
    }
}
