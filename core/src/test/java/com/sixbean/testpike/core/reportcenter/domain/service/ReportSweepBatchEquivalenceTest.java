package com.sixbean.testpike.core.reportcenter.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.common.domain.component.ProjectOwners;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportGenerateInput;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportView;
import com.sixbean.testpike.core.reportcenter.domain.component.CaliberBlockRunner;
import com.sixbean.testpike.core.reportcenter.domain.component.ReportSweepBatchSupport;
import com.sixbean.testpike.core.reportcenter.domain.service.ReportCenterService;
import com.sixbean.testpike.core.support.CountingNamedParameterJdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Equivalence contract for the batched report sweep: the grouped-fetch path must
 * produce, for identical inputs, the same snapshot rows, the same payload fields
 * and the same digest recipients as the old per-project loop, while issuing one
 * statement per caliber instead of one per project.
 */
@SpringBootTest(classes = CoreApplication.class)
class ReportSweepBatchEquivalenceTest {

    @Autowired
    private ReportSweepBatchSupport support;

    @Autowired
    private ReportCenterService reportCenterService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CaliberBlockRunner caliberBlockRunner;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private ProjectOwners projectOwners;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private SystemConfigReader systemConfigReader;

    private LocalDateTime[] weekWindow() {
        Timestamp start = jdbcTemplate.queryForObject(
                "SELECT date_trunc('week', now() - interval '7 days')", Timestamp.class);
        Timestamp end = jdbcTemplate.queryForObject(
                "SELECT date_trunc('week', now())", Timestamp.class);
        return new LocalDateTime[] {start.toLocalDateTime(), end.toLocalDateTime()};
    }

    private List<Long> samplePids() {
        List<Long> active = new ArrayList<>(projectService.activeProjectIds());
        assertTrue(!active.isEmpty(), "baseline active projects expected in the slot database");
        return active.subList(0, Math.min(4, active.size()));
    }

    @Test
    void batchPayloadsMatchPerProjectGenerate() throws Exception {
        LocalDateTime[] window = weekWindow();
        List<Long> pids = samplePids();
        Map<Long, Map<String, ObjectNode>> blocks = support.buildProjectBlocks(window[0], window[1], pids);
        for (Long pid : pids) {
            ReportView view = reportCenterService.generate(0L, new ReportGenerateInput(
                    1, 1, pid, window[0].toString(), window[1].toString()));
            String batched = support.envelopePayload(1, "project", pid, window[0], window[1], blocks.get(pid));
            assertTrue(jsonEquals(objectMapper.readTree(view.payloadJson()), objectMapper.readTree(batched)),
                    "payload mismatch for project " + pid + " at "
                            + firstDiff(objectMapper.readTree(view.payloadJson()), objectMapper.readTree(batched), ""));
        }
    }

    @Test
    void batchUpsertIsIdempotentAndReturnsStableIds() {
        LocalDateTime[] window = weekWindow();
        List<Long> pids = samplePids();
        Map<Long, String> payloads = support.projectPayloads(1, window[0], window[1], pids);
        Map<Long, ReportView> first = support.batchUpsertProjectReports(1, window[0], window[1], payloads, 0L);
        assertEquals(pids.size(), first.size());
        for (Long pid : pids) {
            assertNotNull(first.get(pid), "report row missing for project " + pid);
            Integer rows = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_report WHERE scope_type = 1 AND scope_id = ? "
                            + "AND report_type = 1 AND period_start = ?",
                    Integer.class, pid, Timestamp.valueOf(window[0]));
            assertEquals(1, rows, "exactly one snapshot row per project key");
        }
        Map<Long, ReportView> second = support.batchUpsertProjectReports(1, window[0], window[1], payloads, 0L);
        for (Long pid : pids) {
            assertEquals(first.get(pid).id(), second.get(pid).id(),
                    "re-sweep must reuse the same row (upsert, not insert) for project " + pid);
        }
    }

    @Test
    void batchNamesAndRecipientsMatchSingleLookups() {
        List<Long> pids = samplePids();
        Map<Long, String> names = support.projectNames(pids);
        Map<Long, LinkedHashSet<Long>> recipients = support.recipientsWithCreator(pids);
        for (Long pid : pids) {
            String single = jdbcTemplate.query(
                    "SELECT name FROM tp_project WHERE id = ?",
                    rs -> rs.next() ? rs.getString(1) : null, pid);
            assertEquals(single, names.get(pid), "name mismatch for project " + pid);
            assertEquals(List.copyOf(projectOwners.resolveWithCreator(pid)), List.copyOf(recipients.get(pid)),
                    "recipient set/order mismatch for project " + pid);
        }
    }

    @Test
    void sweepIssuesOneStatementPerCaliberNotPerProject() {
        LocalDateTime[] window = weekWindow();
        List<Long> pids = samplePids();
        CountingNamedParameterJdbcTemplate counting =
                new CountingNamedParameterJdbcTemplate(new JdbcTemplate(dataSource));
        ReportSweepBatchSupport local =
                new ReportSweepBatchSupport(counting, objectMapper, caliberBlockRunner, systemConfigReader);
        local.buildProjectBlocks(window[0], window[1], pids);
        assertEquals(ReportSweepBatchSupport.ASSEMBLED_CODES.size(), counting.count.get(),
                "one grouped statement per assembled caliber");
        Map<Long, String> payloads = local.projectPayloads(1, window[0], window[1], pids);
        counting.count.set(0);
        local.batchUpsertProjectReports(1, window[0], window[1], payloads, 0L);
        assertTrue(counting.count.get() <= 2, "upsert must be chunked, never one write per project");
    }

    /** Path of the first semantic difference, for assertion diagnostics only. */
    private String firstDiff(JsonNode a, JsonNode b, String path) {
        if (a.isObject() && b.isObject()) {
            Iterator<String> fields = a.fieldNames();
            while (fields.hasNext()) {
                String name = fields.next();
                if (!b.has(name)) {
                    return path + "/" + name + " (missing in batched)";
                }
                if (!jsonEquals(a.get(name), b.get(name))) {
                    String why = firstDiff(a.get(name), b.get(name), path + "/" + name);
                    return why.isEmpty() ? path + "/" + name + " values " + a.get(name) + " vs " + b.get(name) : why;
                }
            }
            Iterator<String> extra = b.fieldNames();
            while (extra.hasNext()) {
                String name = extra.next();
                if (!a.has(name)) {
                    return path + "/" + name + " (extra in batched)";
                }
            }
            return "";
        }
        if (a.isArray() && b.isArray()) {
            if (a.size() != b.size()) {
                return path + " size " + a.size() + " vs " + b.size();
            }
            for (int i = 0; i < a.size(); i++) {
                if (!jsonEquals(a.get(i), b.get(i))) {
                    String why = firstDiff(a.get(i), b.get(i), path + "[" + i + "]");
                    return why.isEmpty() ? path + "[" + i + "] values " + a.get(i) + " vs " + b.get(i) : why;
                }
            }
            return "";
        }
        return jsonEquals(a, b) ? "" : path + " values " + a + " vs " + b;
    }

    /** Order-insensitive deep equality: jsonb re-sorts object keys on storage. */
    private boolean jsonEquals(JsonNode a, JsonNode b) {
        if (a.isObject() && b.isObject()) {
            if (a.size() != b.size()) {
                return false;
            }
            Iterator<String> fields = a.fieldNames();
            while (fields.hasNext()) {
                String name = fields.next();
                if (!b.has(name) || !jsonEquals(a.get(name), b.get(name))) {
                    return false;
                }
            }
            return true;
        }
        if (a.isArray() && b.isArray()) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!jsonEquals(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (a.isNumber() && b.isNumber()) {
            return a.decimalValue().compareTo(b.decimalValue()) == 0;
        }
        return a.equals(b);
    }

}
