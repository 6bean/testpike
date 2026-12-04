package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.DraftRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.apitest.domain.service.ApiCollectionService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRequestService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Draft run: dispatch the editor's current form content without writing the
 * request definition.
 * <p>Contract: the frozen payload rides the run row ({@code source='draft'}) and
 * the dispatch envelope is assembled from it through the same single build path a
 * saved run uses — so "what you see is what gets sent" holds by construction, the
 * saved definition row stays byte-identical, and both sources stay listed under
 * the same request history with their source visible.
 * <p>A draft without method/path is refused by name before dispatch; a draft run
 * without an environment records the honest reason on the row and never queues an
 * executor task.
 * <p>Real dev database, zero mocks; fixture-owned project cleaned in finally.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunDraftRunTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private ApiRunService apiRunService;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void draft_run_dispatches_current_form_and_leaves_definition_untouched() throws Exception {
        Fixture f = createFixture("drf");
        try {
            long requestId = newRequest(f);

            ApiRunInfo info = apiRunService.createDraft(1L, new DraftRunCreateInput(requestId, f.envId(),
                    "{\"method\":\"POST\",\"urlPath\":\"/api/v1/live\","
                            + "\"headers\":[{\"name\":\"X-Draft\",\"value\":\"draft-value\"}],"
                            + "\"body\":{\"amount\":42},"
                            + "\"assertions\":[{\"type\":\"status\",\"expect\":200}]}"));

            assertEquals("draft", info.source(), "the run row must report its source as draft");
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT source, draft_snapshot::text AS draftSnapshot FROM tp_apitest_run WHERE id = ?",
                    info.id());
            assertEquals("draft", row.get("source"));
            assertNotNull(row.get("draftSnapshot"), "the frozen payload must ride the run row");

            JsonNode env = latestEnvelope(f.projectId());
            assertEquals("POST", env.path("method").asText(), "envelope must carry the draft method");
            assertEquals("/api/v1/live", env.path("urlPath").asText(), "envelope must carry the draft path");
            assertEquals("draft-value", env.path("headers").path("X-Draft").asText(),
                    "envelope headers must come from the draft payload, got: " + env.path("headers"));
            assertFalse(env.path("headers").has("X-Saved"),
                    "a header that exists only on the saved definition must not leak into the draft run");
            assertEquals(42, env.path("body").path("amount").asInt(),
                    "envelope body must come from the draft payload");
            assertEquals("status", env.path("assertions").get(0).path("type").asText(),
                    "assertions must come from the draft payload");

            Map<String, Object> saved = jdbc.queryForMap(
                    "SELECT method, url_path AS urlPath FROM tp_apitest_request WHERE id = ?", requestId);
            assertEquals("GET", saved.get("method"), "a draft run must never rewrite the saved definition");
            assertEquals("/api/v1/saved", saved.get("urlPath"),
                    "a draft run must never rewrite the saved definition");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void saved_run_still_assembles_from_definition_and_reports_saved_source() throws Exception {
        Fixture f = createFixture("sav");
        try {
            long requestId = newRequest(f);

            ApiRunInfo info = apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));

            assertEquals("saved", info.source(), "a definition run must keep the saved source");
            JsonNode env = latestEnvelope(f.projectId());
            assertEquals("GET", env.path("method").asText());
            assertEquals("/api/v1/saved", env.path("urlPath").asText());
            assertEquals("saved-value", env.path("headers").path("X-Saved").asText(),
                    "the saved run keeps assembling from the definition row, got: " + env.path("headers"));
        } finally {
            cleanup(f);
        }
    }

    @Test
    void draft_without_method_or_path_is_refused_by_name_and_writes_nothing() {
        Fixture f = createFixture("ref");
        try {
            long requestId = newRequest(f);
            int before = runCount(requestId);

            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.createDraft(1L,
                            new DraftRunCreateInput(requestId, f.envId(), "{\"method\":\"\"}")));

            assertTrue(ex.getMessage().contains("草稿内容不完整"), // no-cjk-keep: asserting user-facing refusal wording
                    "the refusal must name the incomplete draft, got: " + ex.getMessage());
            assertEquals(before, runCount(requestId),
                    "a refused draft must not leave a run row behind");
            assertEquals(0, execTaskCount(f.projectId()),
                    "a refused draft must never queue an executor task");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void draft_assertion_row_outside_the_row_contract_is_refused_by_name_and_writes_nothing() {
        Fixture f = createFixture("arf");
        try {
            long requestId = newRequest(f);
            int before = runCount(requestId);

            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.createDraft(1L, new DraftRunCreateInput(requestId, f.envId(),
                            "{\"method\":\"GET\",\"urlPath\":\"/actuator/health\","
                                    + "\"assertions\":[{\"type\":\"status\",\"expected\":200}]}")));

            assertTrue(ex.getMessage().contains("第 1 条"), // no-cjk-keep: asserting user-facing refusal wording
                    "the refusal must name the offending row position, got: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("expect"),
                    "the refusal must name the field to fix, got: " + ex.getMessage());
            assertEquals(before, runCount(requestId),
                    "a refused draft must not leave a run row behind");
            assertEquals(0, execTaskCount(f.projectId()),
                    "a refused draft must never queue an executor task");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void draft_body_assertion_row_keeps_its_judging_path_on_dispatch() throws Exception {
        Fixture f = createFixture("arb");
        try {
            long requestId = newRequest(f);

            apiRunService.createDraft(1L, new DraftRunCreateInput(requestId, f.envId(),
                    "{\"method\":\"GET\",\"urlPath\":\"/actuator/health\","
                            + "\"assertions\":[{\"type\":\"status\",\"expect\":200},"
                            + "{\"type\":\"body\",\"path\":\"$.status\",\"op\":\"exact\",\"expect\":\"UP\"}]}"));

            JsonNode rows = latestEnvelope(f.projectId()).path("assertions");
            assertEquals(2, rows.size(), "both judged rows must ride the envelope, got: " + rows);
            assertEquals("$.status", rows.get(1).path("path").asText(),
                    "the JsonPath of a body row must survive dispatch, got: " + rows.get(1));
            assertEquals("UP", rows.get(1).path("expect").asText(),
                    "the expected value of a body row must survive dispatch, got: " + rows.get(1));
        } finally {
            cleanup(f);
        }
    }

    @Test
    void draft_without_environment_records_honest_reason_and_never_dispatches() {
        Fixture f = createFixture("noenv");
        try {
            long requestId = newRequest(f);

            ApiRunInfo info = apiRunService.createDraft(1L, new DraftRunCreateInput(requestId, null,
                    "{\"method\":\"GET\",\"urlPath\":\"/api/v1/live\"}"));

            assertEquals("draft", info.source());
            assertTrue(info.errorMsg().contains("envId"),
                    "the row must carry the honest not-dispatched reason, got: " + info.errorMsg());
            assertEquals(0, execTaskCount(f.projectId()),
                    "no environment means nothing is queued for the executor");
        } finally {
            cleanup(f);
        }
    }

    // ---- fixtures (same posture as ApiTestEnvelopeAuthResolutionTest) ----

    private record Fixture(long projectId, long envId, long collectionId) {
    }

    private Fixture createFixture(String tag) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String code = "draft" + tag + suffix;
        jdbc.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "draft-" + code, code);
        long projectId = jdbc.queryForObject("SELECT id FROM tp_project WHERE code = ?",
                Long.class, code);
        long envId = jdbc.queryForObject("INSERT INTO tp_project_env (project_id, name, base_url, "
                        + "config_json) VALUES (?, ?, ?, '{}'::jsonb) RETURNING id",
                Long.class, projectId, "env-" + code, "http://draft-" + projectId + ".test");
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(projectId, 0L, "draft-collection-" + code, null));
        return new Fixture(projectId, envId, root.id());
    }

    private long newRequest(Fixture f) {
        ApiRequestInfo req = apiRequestService.create(1L, new RequestSaveInput(
                f.collectionId(), "saved-request", "GET", "/api/v1/saved",
                "[{\"name\":\"X-Saved\",\"value\":\"saved-value\"}]", null,
                "{}", "[{\"type\":\"status\",\"expect\":200}]"));
        return req.id();
    }

    private JsonNode latestEnvelope(long projectId) throws Exception {
        String actionJson = jdbc.queryForObject(
                "SELECT action_json FROM tp_exec_task WHERE project_id = ? ORDER BY id DESC LIMIT 1",
                String.class, projectId);
        return MAPPER.readTree(actionJson);
    }

    private int runCount(long requestId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM tp_apitest_run WHERE request_id = ?",
                Integer.class, requestId);
        return n == null ? 0 : n;
    }

    private int execTaskCount(long projectId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM tp_exec_task WHERE project_id = ?",
                Integer.class, projectId);
        return n == null ? 0 : n;
    }

    private void cleanup(Fixture f) {
        jdbc.update("DELETE FROM tp_exec_task WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_apitest_run WHERE request_id IN "
                + "(SELECT id FROM tp_apitest_request WHERE collection_id = ?)", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_request WHERE collection_id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_collection WHERE id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_project_env WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_project WHERE id = ?", f.projectId());
    }
}
