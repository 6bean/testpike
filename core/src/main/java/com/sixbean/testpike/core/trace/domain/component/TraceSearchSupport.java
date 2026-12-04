package com.sixbean.testpike.core.trace.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchHit;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchInput;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Read-only search over the two raw process stores: execution step snapshots
 * (gzip bodies written by the executor) and dialog process frames.
 *
 * <p>Visibility is enforced in the query itself, never after the fact: every
 * execution row is joined to its task and constrained by the project, and
 * every dialog frame is joined to its session and constrained by project AND
 * session owner, so another project or another account yields zero rows
 * instead of a filtered-after-read leak. A zero-row outcome is reported
 * honestly with the searched scope rather than as an error.
 *
 * <p>Result size is bounded twice: the candidate scan cap keeps one call from
 * walking an unbounded history, and the row cap keeps the returned preview
 * list small. Both are hot-updatable config keys with shipped defaults; a row
 * cap above the ceiling is clamped so a mis-set value cannot flood the dialog.
 */
@Component
public class TraceSearchSupport {

    /** Result row cap key (hot-updatable). */
    public static final String KEY_MAX_ROWS = "trace.search.max-rows";
    /** Candidate scan cap key (hot-updatable). */
    public static final String KEY_SCAN_ROWS = "trace.search.scan-rows";

    static final int DEFAULT_MAX_ROWS = 50;
    static final int MAX_ROWS_CEILING = 200;
    static final int DEFAULT_SCAN_ROWS = 400;
    static final int SCAN_ROWS_CEILING = 4000;
    static final int DEFAULT_DAYS = 7;
    static final int MAX_DAYS = 30;
    /** Preview character budget per row. */
    static final int PREVIEW_CHARS = 400;

    private final JdbcTemplate jdbcTemplate;
    private final ConfigService configService;

    public TraceSearchSupport(JdbcTemplate jdbcTemplate, ConfigService configService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
    }

    /**
 * Run one bounded search under the caller's visible segment.
 *
 * @param input server-carried project and account plus the model filters
 * @return matched previews (newest first) and an honesty note
 */
    public TraceSearchResult search(TraceSearchInput input) {
        if (input == null || input.projectId() == null) {
            throw new IllegalArgumentException("projectId is required for a trace search");
        }
        long projectId = input.projectId();
        Long operatorId = input.operatorId();
        String keyword = input.keyword() == null ? "" : input.keyword().trim();
        String source = input.source() == null ? "all" : input.source().trim().toLowerCase(Locale.ROOT);
        int days = clamp(input.days(), DEFAULT_DAYS, 1, MAX_DAYS);
        int limit = clamp(input.limit(), maxRows(), 1, MAX_ROWS_CEILING);
        int scanCap = clamp(null, scanRows(), 1, SCAN_ROWS_CEILING);

        List<TraceSearchHit> hits = new ArrayList<>();
        boolean execSearched = !"chat".equals(source);
        boolean chatSearched = !"exec".equals(source) && operatorId != null;
        boolean execScanSaturated = false;

        if (execSearched) {
            execScanSaturated = collectExec(projectId, input.caseId(), days, keyword, scanCap, limit, hits);
        }
        if (chatSearched && hits.size() < limit) {
            collectChat(projectId, operatorId, days, keyword, scanCap, limit - hits.size(), hits);
        }

        hits.sort(Comparator.comparing(TraceSearchHit::createdAt).reversed());
        if (hits.size() > limit) {
            hits = new ArrayList<>(hits.subList(0, limit));
        }
        return new TraceSearchResult(List.copyOf(hits),
                note(projectId, days, source, operatorId, hits.size(), scanCap, execScanSaturated));
    }

    /** Collect execution snapshot previews; returns whether the scan cap was hit. */
    private boolean collectExec(long projectId, Long caseId, int days, String keyword,
                                int scanCap, int limit, List<TraceSearchHit> hits) {
        StringBuilder sql = new StringBuilder("""
                SELECT s.id, s.task_id, s.step_no, s.kind, s.created_at,
                       s.request_snapshot, s.response_snapshot, s.assertions_snapshot
                FROM tp_exec_step_snapshot s
                JOIN tp_exec_task t ON t.id = s.task_id
                WHERE t.project_id = ? AND s.created_at >= now() - make_interval(days => ?)
                """);
        List<Object> args = new ArrayList<>();
        args.add(projectId);
        args.add(days);
        if (caseId != null) {
            sql.append(" AND t.case_id = ?");
            args.add(caseId);
        }
        sql.append(" ORDER BY s.created_at DESC, s.step_no DESC LIMIT ?");
        args.add(scanCap);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        boolean saturated = rows.size() >= scanCap;
        String needle = keyword.toLowerCase(Locale.ROOT);
        for (Map<String, Object> row : rows) {
            if (hits.size() >= limit) {
                break;
            }
            String request = gunzip(row.get("request_snapshot"));
            String response = gunzip(row.get("response_snapshot"));
            String assertions = gunzip(row.get("assertions_snapshot"));
            String matched = firstMatch(needle, request, response, assertions);
            if (matched == null) {
                continue;
            }
            long taskId = asLong(row.get("task_id"));
            int stepNo = asInt(row.get("step_no"));
            String kind = row.get("kind") == null ? "step" : String.valueOf(row.get("kind"));
            hits.add(new TraceSearchHit("exec", asLong(row.get("id")), taskId,
                    "exec-task:" + taskId + ":step:" + stepNo,
                    "execution task " + taskId + " step " + stepNo + " (" + kind + ")",
                    preview(matched),
                    "/execution?tab=process",
                    asTimestamp(row.get("created_at"))));
        }
        return saturated;
    }

    /** Collect dialog frame previews scoped by project and session owner. */
    private void collectChat(long projectId, long operatorId, int days, String keyword,
                             int scanCap, int limit, List<TraceSearchHit> hits) {
        StringBuilder sql = new StringBuilder("""
                SELECT f.id, f.session_id, f.seq, f.event_type, f.payload, f.created_at
                FROM tp_ai_chat_frame f
                JOIN tp_ai_chat_session s ON s.id = f.session_id
                WHERE s.project_id = ? AND s.user_id = ?
                  AND f.created_at >= now() - make_interval(days => ?)
                """);
        List<Object> args = new ArrayList<>();
        args.add(projectId);
        args.add(operatorId);
        args.add(days);
        if (!keyword.isEmpty()) {
            sql.append(" AND POSITION(lower(?) IN lower(coalesce(f.payload, ''))) > 0");
            args.add(keyword);
        }
        sql.append(" ORDER BY f.created_at DESC, f.seq DESC LIMIT ?");
        args.add(scanCap);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> row : rows) {
            if (hits.size() >= limit) {
                break;
            }
            long sessionId = asLong(row.get("session_id"));
            long seq = asLong(row.get("seq"));
            String eventType = row.get("event_type") == null ? "frame" : String.valueOf(row.get("event_type"));
            String payload = row.get("payload") == null ? "" : String.valueOf(row.get("payload"));
            hits.add(new TraceSearchHit("chat", asLong(row.get("id")), sessionId,
                    "chat-session:" + sessionId + ":seq:" + seq,
                    "dialog session " + sessionId + " frame " + seq + " (" + eventType + ")",
                    preview(payload),
                    "/ai/chat?session=" + sessionId,
                    asTimestamp(row.get("created_at"))));
        }
    }

    /** First body that carries the keyword, or the request body when unfiltered. */
    private static String firstMatch(String needle, String... bodies) {
        String fallback = null;
        for (String body : bodies) {
            if (body == null || body.isBlank()) {
                continue;
            }
            if (fallback == null) {
                fallback = body;
            }
            if (needle.isEmpty() || body.toLowerCase(Locale.ROOT).contains(needle)) {
                return body;
            }
        }
        return needle.isEmpty() ? fallback : null;
    }

    /** Bound one body to the preview budget so a raw dump never rides inline. */
    static String preview(String body) {
        if (body == null) {
            return "";
        }
        String single = body.replaceAll("\\s+", " ").trim();
        return single.length() <= PREVIEW_CHARS ? single : single.substring(0, PREVIEW_CHARS) + "…";
    }

    /** Honest scope line: what was searched, what was capped, what was left out. */
    private static String note(long projectId, int days, String source, Long operatorId,
                               int hitCount, int scanCap, boolean scanSaturated) {
        StringBuilder note = new StringBuilder();
        note.append("Searched project ").append(projectId)
                .append(" over the last ").append(days).append(" day(s)");
        if ("exec".equals(source)) {
            note.append(" in execution step snapshots only");
        } else if ("chat".equals(source)) {
            note.append(" in dialog process frames only");
        } else {
            note.append(" in execution step snapshots and dialog process frames");
        }
        note.append(". ");
        if (hitCount == 0) {
            note.append("No matching process records in this scope");
        } else {
            note.append("Matched ").append(hitCount)
                    .append(" record(s); each preview shows at most ")
                    .append(PREVIEW_CHARS).append(" characters and the reference plus page anchor reach the full record");
        }
        if (scanSaturated) {
            note.append(". Candidate scan stopped at ").append(scanCap)
                    .append(" recent rows, so older history inside the window was not scanned");
        }
        if (!"exec".equals(source) && operatorId == null) {
            note.append(". No current account was supplied, so dialog frames were skipped"
                    + " (execute snapshots are project-scoped and were searched)");
        }
        return note.toString();
    }

    /** Hot key read with clamp: an unparsable or out-of-range value falls back. */
    private int maxRows() {
        return configured(KEY_MAX_ROWS, DEFAULT_MAX_ROWS, MAX_ROWS_CEILING);
    }

    private int scanRows() {
        return configured(KEY_SCAN_ROWS, DEFAULT_SCAN_ROWS, SCAN_ROWS_CEILING);
    }

    private int configured(String key, int fallback, int ceiling) {
        String raw = configService.getValue(key, String.valueOf(fallback));
        try {
            return clamp(Integer.parseInt(raw.trim()), fallback, 1, ceiling);
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
    }

    private static int clamp(Integer value, int fallback, int lower, int upper) {
        int effective = value == null ? fallback : value;
        return Math.max(lower, Math.min(upper, effective));
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static int asInt(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static String asTimestamp(Object value) {
        if (value instanceof Timestamp stamp) {
            return stamp.toLocalDateTime().toString();
        }
        return value == null ? "" : String.valueOf(value);
    }

    /** Snapshot bodies are gzip on disk; unreadable bytes degrade to empty. */
    static String gunzip(Object stored) {
        if (!(stored instanceof byte[] gzip) || gzip.length == 0) {
            return null;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gzip));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            in.transferTo(out);
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("trace snapshot gunzip failed", unreadable);
        }
    }
}
