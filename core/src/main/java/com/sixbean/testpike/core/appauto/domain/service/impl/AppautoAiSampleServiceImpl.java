package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAiSampleCacheHitRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAiSampleInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoAiSampleRecordRequest;
import com.sixbean.testpike.core.appauto.domain.service.AppautoAiSampleService;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


@Service
public class AppautoAiSampleServiceImpl implements AppautoAiSampleService {

 
    // WE S2 "dom" is the Web-family provenance (anchor rebuilt from a DOM
    // snapshot after a redesign). Single source for suggestion + sample doors.
    static final Set<String> HIT_SOURCES = Set.of("vision", "a11y", "cache", "manual", "dom");

 
    static final Set<String> REVIEW_RESULTS = Set.of("confirmed", "rejected");

    private static final String SELECT_COLUMNS = """
            id, project_id, case_id, device_id, step_no, anchor, hit_source,
            review_result, x, y, source_task_id, created_at
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ExecTaskService execTaskService;

    public AppautoAiSampleServiceImpl(NamedParameterJdbcTemplate jdbc,
                                      ExecTaskService execTaskService) {
        this.jdbc = jdbc;
        this.execTaskService = execTaskService;
    }

    @Override
    public long recordSample(AppautoAiSampleInput input) {
        validate(input);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", input.projectId())
                .addValue("cid", input.caseId())
                .addValue("dev", input.deviceId())
                .addValue("stepNo", input.stepNo())
                .addValue("anchor", input.anchor().trim())
                .addValue("source", normalize(input.hitSource()))
                .addValue("result", normalize(input.reviewResult()))
                .addValue("x", input.x())
                .addValue("y", input.y())
                .addValue("srcTask", input.sourceTaskId());
        Long id = jdbc.queryForObject("""
                INSERT INTO tp_appauto_ai_sample
                    (project_id, case_id, device_id, step_no, anchor, hit_source,
                     review_result, x, y, source_task_id)
                VALUES (:pid, :cid, :dev, :stepNo, :anchor, :source,
                        :result, :x, :y, :srcTask)
                RETURNING id
                """, params, Long.class);
        return id == null ? 0L : id;
    }

    @Override
    public Map<String, Object> findCacheHit(long caseId, Long deviceId, int stepNo,
                                            String anchor) {
        if (anchor == null || anchor.isBlank()) {
            return null;
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("cid", caseId)
                .addValue("dev", deviceId)
                .addValue("stepNo", stepNo)
                .addValue("anchor", anchor.trim());
        List<Map<String, Object>> rows = jdbc.queryForList(cacheHitSql(), params);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("sampleId", row.get("id"));
        hit.put("source", row.get("hit_source"));
        hit.put("x", row.get("x"));
        hit.put("y", row.get("y"));
        hit.put("anchor", row.get("anchor"));
        return hit;
    }

    
    private String cacheHitSql() {
        return """
                SELECT id, hit_source, x, y, anchor
                FROM tp_appauto_ai_sample
                WHERE case_id = :cid AND step_no = :stepNo AND anchor = :anchor
                  AND review_result = 'confirmed' AND x IS NOT NULL AND y IS NOT NULL
                  AND device_id IS NOT DISTINCT FROM :dev
                ORDER BY created_at DESC, id DESC
                LIMIT 1
                """;
    }

    @Override
    public List<Map<String, Object>> listSamples(long projectId, long caseId, int limit) {
        int cap = Math.min(Math.max(limit, 1), 500);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("cid", caseId)
                .addValue("cap", cap);
        return jdbc.queryForList("SELECT " + SELECT_COLUMNS + """
                FROM tp_appauto_ai_sample
                WHERE project_id = :pid AND case_id = :cid
                ORDER BY created_at DESC, id DESC
                LIMIT :cap
                """, params).stream().map(AppautoAiSampleServiceImpl::toCamel).toList();
    }

    
    private static Map<String, Object> toCamel(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sampleId", row.get("id"));
        out.put("projectId", row.get("project_id"));
        out.put("caseId", row.get("case_id"));
        out.put("deviceId", row.get("device_id"));
        out.put("stepNo", row.get("step_no"));
        out.put("anchor", row.get("anchor"));
        out.put("hitSource", row.get("hit_source"));
        out.put("reviewResult", row.get("review_result"));
        out.put("x", row.get("x"));
        out.put("y", row.get("y"));
        out.put("sourceTaskId", row.get("source_task_id"));
        out.put("createdAt", row.get("created_at"));
        return out;
    }

    @Override
    public Map<String, Object> hitRateStats(long projectId, long caseId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("cid", caseId);
        Map<String, Object> agg = jdbc.queryForMap("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE review_result = 'confirmed') AS confirmed,
                       count(*) FILTER (WHERE review_result = 'rejected') AS rejected
                FROM tp_appauto_ai_sample
                WHERE project_id = :pid AND case_id = :cid
                """, params);
        long total = ((Number) agg.get("total")).longValue();
        long confirmed = ((Number) agg.get("confirmed")).longValue();
        long rejected = ((Number) agg.get("rejected")).longValue();
        double rate = total == 0 ? 0.0 : Math.round(confirmed * 10000.0 / total) / 10000.0;
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", total);
        stats.put("confirmed", confirmed);
        stats.put("rejected", rejected);
        stats.put("confirmRate", rate);
        return stats;
    }

    @Override
    public long recordFromExecutor(AppautoAiSampleRecordRequest request) {
        ExecTaskInfo task = resolveTask(request == null ? null : request.taskId(),
                "appauto.aiSample.err.taskRequiredRecord");
        return recordSample(new AppautoAiSampleInput(task.projectId(), task.caseId(),
                request.deviceId(), request.stepNo(), request.anchor(),
                request.hitSource(), request.reviewResult(), request.x(), request.y(),
                task.id()));
    }

    @Override
    public Map<String, Object> cacheHitForExecutor(AppautoAiSampleCacheHitRequest request) {
        ExecTaskInfo task = resolveTask(request == null ? null : request.taskId(),
                "appauto.aiSample.err.taskRequiredCacheHit");
        if (request.stepNo() == null) {
            throw new ServiceException("The same-screen history read is missing its step number, so the"
                    + " anchor cannot be checked and the read is refused - fill in the step number in the"
                    + " query on the \"Locator sample library\" list, then retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.stepNoRequired");
        }
        Map<String, Object> hit = findCacheHit(task.caseId(), request.deviceId(),
                request.stepNo(), request.anchor());
        return hit == null ? Map.of() : hit;
    }

    
    private ExecTaskInfo resolveTask(Long taskId, String missingTaskMessageKey) {
        if (taskId == null) {
            throw new ServiceException("The request is missing the exec task id, so the case ownership"
                    + " cannot be checked and it is refused - retry with the exec task id included (copy it from"
                    + " the \"Execution monitor\" page)", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey(missingTaskMessageKey);
        }
        return execTaskService.get(taskId);
    }

    private void validate(AppautoAiSampleInput input) {
        if (input.projectId() == null || input.caseId() == null) {
            throw new ServiceException("The locator sample is missing its project or case id, so it"
                    + " cannot be stored - start the capture from \"Case details\" of a specific case so"
                    + " both ids come with the entry (\"Case details\" page)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.projectOrCaseRequired");
        }
        if (input.stepNo() == null || input.stepNo() < 0) {
            throw new ServiceException("The locator sample step number is invalid (it must be 0 or"
                    + " larger) - set it to 0 or a bigger integer (write it as e.g. 1) and check the step"
                    + " list on the \"Case details\" page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.stepNoInvalid");
        }
        if (input.anchor() == null || input.anchor().isBlank()) {
            throw new ServiceException("The locator sample is missing its same-screen anchor signature"
                    + " (reads and writes share one anchor, and a sample without it is unusable) - keep the"
                    + " anchor on the capture entry, or paste it when adding the sample by hand on the"
                    + " \"Locator sample library\" page, then retry", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.anchorRequired");
        }
        String source = normalize(input.hitSource());
        if (!HIT_SOURCES.contains(source)) {
            throw new ServiceException("The locator sample source is invalid: " + input.hitSource()
                    + " - select one of vision/a11y/cache/manual in the source field of the form on the"
                    + " \"Locator sample library\" page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.hitSourceInvalid", input.hitSource());
        }
        String result = normalize(input.reviewResult());
        if (!REVIEW_RESULTS.contains(result)) {
            throw new ServiceException("The locator sample review result is invalid: "
                    + input.reviewResult() + " - select confirmed or rejected in the review form on the"
                    + " \"Locator sample library\" page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.reviewResultInvalid", input.reviewResult());
        }
        if ("confirmed".equals(result) && (input.x() == null || input.y() == null)) {
            throw new ServiceException("A confirmed sample is missing its coordinates - a confirmation"
                    + " must carry a reusable click point (without coordinates the sample is kept as a"
                    + " rejection record only) - pick the click point on the screen in the review dialog"
                    + " on the \"Locator sample library\" page, then confirm",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.aiSample.err.confirmNeedsCoords");
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }
}
