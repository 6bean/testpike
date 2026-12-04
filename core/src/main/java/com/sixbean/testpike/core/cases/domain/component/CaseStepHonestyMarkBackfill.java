package com.sixbean.testpike.core.cases.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.webelement.PrototypeHonestyMarks;
import com.sixbean.testpike.core.webelement.domain.component.WebElementPageKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Save-door honesty-mark backfill for prototype-cited steps.
 * <p>Why this exists: the stage-2 prompt bridge can only inject prototype
 * digests for elements the library already knows, but the picture doors book
 * the controls of the very script being saved AFTER generation happened — so
 * the wording rule ("carry the unmeasured literal when citing a candidate")
 * is structurally unsatisfiable on the first round (the live ablation window
 * measured candidates=2, marks=0). This component closes the ordering gap
 * deterministically at the same save door: a step whose script navigates a
 * page holding prototype-sourced candidates (still unmeasured, state=0)
 * carries the shared literal in tp_case_step.description without ever
 * depending on model-side wording.
 * <p>Confirmation semantics: pages whose prototype rows have been promoted to
 * confirmed leave zero marks (the elements now have execution evidence), and
 * a step whose element references are ALL confirmed ledger rows on that page
 * is skipped — the mark speaks only about unmeasured references.
 * <p>Idempotency (R28): a description that already carries the literal is
 * never rewritten, so an identical document replaying through the door
 * writes zero rows and leaves updated_at frozen.
 * <p>Fail-soft contract (same posture as the candidate ledgers and the anchor
 * backfill at this door): any parse or update failure is one WARN line and
 * NEVER blocks the save.
 */
@Component
public class CaseStepHonestyMarkBackfill {

    private static final Logger log =
            LoggerFactory.getLogger(CaseStepHonestyMarkBackfill.class);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final WebElementPageKeys pageKeys;
    private final CaseStepScriptAnchorBackfill refsReader;

    public CaseStepHonestyMarkBackfill(JdbcTemplate jdbcTemplate,
                                       ObjectMapper objectMapper,
                                       WebElementPageKeys pageKeys,
                                       CaseStepScriptAnchorBackfill refsReader) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.pageKeys = pageKeys;
        this.refsReader = refsReader;
    }

    /**
     * Land the honesty mark on every case step that operates on a page with
     * unmeasured prototype candidates.
     *
     * @param caseId     case owning the current step rows
     * @param actionJson saved action document text (goto pages read from it)
     * @return number of step rows actually rewritten (0 = nothing changed)
     */
    public int backfill(long caseId, String actionJson) {
        try {
            return doBackfill(caseId, actionJson);
        } catch (Exception soft) {
            log.warn("step honesty mark backfill skipped (save never blocked) "
                    + "caseId={}: {}", caseId, soft.toString());
            return 0;
        }
    }

    private int doBackfill(long caseId, String actionJson) throws Exception {
        if (actionJson == null || actionJson.isBlank()) {
            return 0;
        }
        long[] head = jdbcTemplate.query(
                "SELECT project_id, version FROM tp_test_case WHERE id = ? AND deleted = 0",
                (rs, n) -> new long[]{rs.getLong(1), rs.getInt(2)}, caseId)
                .stream().findFirst().orElse(null);
        if (head == null) {
            return 0;
        }
        long projectId = head[0];
        Set<String> unmeasuredPages = new HashSet<>(jdbcTemplate.queryForList(
                "SELECT DISTINCT page_key FROM tp_web_element WHERE project_id = ?"
                        + " AND state = 0 AND evidence ->> 'source' = 'prototype'",
                String.class, projectId));
        if (unmeasuredPages.isEmpty()) {
            return 0;
        }
        Map<Integer, String> pageByStep = pagesByStep(objectMapper.readTree(actionJson));
        if (pageByStep.isEmpty()) {
            return 0;
        }
        Map<Integer, List<String>> refsByStep = refsReader.refsByStep(actionJson);
        Set<String> confirmedRefs = new HashSet<>(jdbcTemplate.queryForList(
                "SELECT page_key || '#' || name FROM tp_web_element"
                        + " WHERE project_id = ? AND state = 1", String.class, projectId));
        List<Object[]> rows = jdbcTemplate.query(
                "SELECT id, step_no, description FROM tp_case_step WHERE case_id = ? AND case_version = ?",
                (rs, n) -> new Object[]{rs.getLong("id"), rs.getInt("step_no"), rs.getString("description")},
                caseId, (int) head[1]);
        int changed = 0;
        for (Object[] row : rows) {
            long id = (Long) row[0];
            int stepNo = (Integer) row[1];
            String description = (String) row[2];
            String rawUrl = pageByStep.get(stepNo);
            if (rawUrl == null) {
                continue;
            }
            String pageKey = pageKeys.pageKey(rawUrl);
            if (pageKey == null || !unmeasuredPages.contains(pageKey)) {
                continue;
            }
            if (onlyConfirmedReferences(stepNo, refsByStep, pageKey, confirmedRefs)) {
                continue;
            }
            String base = description == null ? "" : description;
            if (base.contains(PrototypeHonestyMarks.UNMEASURED_MARK)) {
                continue;
            }
            String landed = base.isBlank()
                    ? PrototypeHonestyMarks.UNMEASURED_MARK
                    : base + "\uFF08" + PrototypeHonestyMarks.UNMEASURED_MARK + "\uFF09";
            jdbcTemplate.update(
                    "UPDATE tp_case_step SET description = ?, updated_at = now() WHERE id = ?",
                    landed, id);
            changed++;
        }
        if (changed > 0) {
            log.info("step honesty marks landed caseId={} rows={}", caseId, changed);
        }
        return changed;
    }

    /** True when the step cites elements and every cited element is confirmed on its page. */
    private static boolean onlyConfirmedReferences(int stepNo,
                                                   Map<Integer, List<String>> refsByStep,
                                                   String pageKey,
                                                   Set<String> confirmedRefs) {
        List<String> refs = refsByStep.get(stepNo);
        if (refs == null || refs.isEmpty()) {
            return false;
        }
        for (String name : refs) {
            if (!confirmedRefs.contains(pageKey + "#" + name)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Step number -> goto page verbatim in force at that step (document order,
     * setup block first). Navigation steps themselves carry no element claim
     * and are absent from the map; nested branch steps inherit the enclosing
     * number, mirroring the anchor backfill numbering (R40).
     */
    private Map<Integer, String> pagesByStep(JsonNode root) {
        LinkedHashMap<Integer, String> out = new LinkedHashMap<>();
        String page = trackBlock(root.path("setup"), null, out, null);
        trackBlock(root.path("steps"), page, out, null);
        return out;
    }

    private String trackBlock(JsonNode steps, String page,
                              Map<Integer, String> out, Integer owner) {
        if (!steps.isArray()) {
            return page;
        }
        String current = page;
        int index = 0;
        for (JsonNode step : steps) {
            index++;
            if (!step.isObject()) {
                continue;
            }
            int stepNo = owner != null ? owner
                    : (step.path("stepNo").isNumber() ? step.path("stepNo").asInt(index) : index);
            if ("goto".equals(step.path("action").asText(""))) {
                String url = gotoUrl(step);
                if (url != null) {
                    current = url;
                }
                continue;
            }
            if (current != null) {
                out.putIfAbsent(stepNo, current);
            }
            current = trackBlock(step.path("steps"), current, out, stepNo);
            current = trackBlock(step.path("elseSteps"), current, out, stepNo);
        }
        return current;
    }

    /** Goto target: the target.url dialect first, else the step-level url. */
    private static String gotoUrl(JsonNode step) {
        String url = step.path("target").path("url").asText("").trim();
        if (url.isEmpty()) {
            url = step.path("url").asText("").trim();
        }
        return url.isEmpty() ? null : url;
    }
}
