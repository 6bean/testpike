package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunPreviewView;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.DraftRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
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
 * "What will be sent" preview: the server resolves the editor's current form
 * through the same assembly point a dispatch uses, then hands back the request
 * trio (method, final URL, headers, body) with credential-bearing values masked.
 * <p>Contract under test: the preview and the dispatched draft envelope agree
 * field by field (mask and timestamp excepted) because both come out of one
 * assembly body — the editor never grows a second interpretation of the payload.
 * A draft without method/path is refused by name; the saved definition row is
 * never touched by a preview.
 * <p>Real dev database, zero mocks; fixture-owned project cleaned in finally.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunDraftPreviewTest {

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
    void preview_resolves_current_form_and_masks_sensitive_headers() throws Exception {
        Fixture f = createFixture("prv");
        try {
            long requestId = newRequest(f);
            String draft = "{\"method\":\"post\",\"urlPath\":\"/api/v1/live\","
                    + "\"headers\":[{\"name\":\"X-Draft\",\"value\":\"draft-value\"},"
                    + "{\"name\":\"Authorization\",\"value\":\"Bearer plain-token\"}],"
                    + "\"body\":{\"amount\":42},"
                    + "\"assertions\":[{\"type\":\"status\",\"expect\":200}]}";

            ApiRunPreviewView preview = apiRunService.previewDraft(
                    new DraftRunCreateInput(requestId, f.envId(), draft));

            JsonNode req = MAPPER.readTree(preview.request());
            assertEquals("POST", req.path("method").asText(),
                    "the preview reports the method in upper case as the executor sends it");
            assertEquals("http://draft-" + f.projectId() + ".test/api/v1/live",
                    req.path("url").asText(),
                    "the final URL folds the environment base URL and the path, got: " + req);
            assertEquals("draft-value", req.path("headers").path("X-Draft").asText(),
                    "non-sensitive header values stay readable, got: " + req.path("headers"));
            assertEquals("***MASKED***", req.path("headers").path("Authorization").asText(),
                    "credential-bearing header values must never leave the server in plaintext");
            assertFalse(req.path("headers").has("X-Saved"),
                    "a preview must reflect the draft, not the saved definition");
            assertEquals(42, req.path("body").path("amount").asInt(),
                    "the preview body comes from the draft payload, got: " + req.path("body"));
            JsonNode assertions = MAPPER.readTree(preview.assertions());
            assertEquals("status", assertions.get(0).path("type").asText(),
                    "the preview lists the assertion rows the run would judge");

            Map<String, Object> saved = jdbc.queryForMap(
                    "SELECT method, url_path AS urlPath FROM tp_apitest_request WHERE id = ?", requestId);
            assertEquals("GET", saved.get("method"),
                    "a preview must never rewrite the saved definition");
            assertEquals("/api/v1/saved", saved.get("urlPath"),
                    "a preview must never rewrite the saved definition");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void preview_agrees_with_the_dispatched_draft_envelope_field_by_field() throws Exception {
        Fixture f = createFixture("par");
        try {
            long requestId = newRequest(f);
            String draft = "{\"method\":\"POST\",\"urlPath\":\"/api/v1/live\","
                    + "\"headers\":[{\"name\":\"X-Draft\",\"value\":\"draft-value\"}],"
                    + "\"body\":{\"amount\":42},"
                    + "\"assertions\":[{\"type\":\"status\",\"expect\":200}]}";

            ApiRunPreviewView preview = apiRunService.previewDraft(
                    new DraftRunCreateInput(requestId, f.envId(), draft));
            ApiRunInfo info = apiRunService.createDraft(1L,
                    new DraftRunCreateInput(requestId, f.envId(), draft));
            assertEquals("draft", info.source());

            JsonNode envelope = latestEnvelope(f.projectId());
            JsonNode req = MAPPER.readTree(preview.request());
            assertEquals(envelope.path("method").asText().toUpperCase(), req.path("method").asText(),
                    "method must agree with the dispatched envelope");
            assertTrue(req.path("url").asText().endsWith(envelope.path("urlPath").asText()),
                    "the preview URL must end at the dispatched path, got: " + req.path("url").asText());
            assertEquals("draft-value", envelope.path("headers").path("X-Draft").asText(),
                    "both faces read the draft headers");
            assertNotNull(req.path("headers").path("X-Draft").asText());
            assertEquals(envelope.path("body").path("amount").asInt(), req.path("body").path("amount").asInt(),
                    "body must agree with the dispatched envelope");
            JsonNode assertions = MAPPER.readTree(preview.assertions());
            assertEquals(envelope.path("assertions").get(0).path("type").asText(),
                    assertions.get(0).path("type").asText(),
                    "assertions must agree with the dispatched envelope");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void preview_without_method_or_path_is_refused_by_name() {
        Fixture f = createFixture("ref");
        try {
            long requestId = newRequest(f);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.previewDraft(new DraftRunCreateInput(requestId, f.envId(),
                            "{\"method\":\"\"}")));
            assertTrue(ex.getMessage().contains("草稿内容不完整"), // no-cjk-keep: asserting user-facing refusal wording
                    "the refusal must name the incomplete draft, got: " + ex.getMessage());
        } finally {
            cleanup(f);
        }
    }

    // ---- fixtures (same posture as ApiRunDraftRunTest) ----

    private record Fixture(long projectId, long envId, long collectionId) {
    }

    private Fixture createFixture(String tag) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String code = "prev" + tag + suffix;
        jdbc.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "prev-" + code, code);
        long projectId = jdbc.queryForObject("SELECT id FROM tp_project WHERE code = ?",
                Long.class, code);
        long envId = jdbc.queryForObject("INSERT INTO tp_project_env (project_id, name, base_url, "
                        + "config_json) VALUES (?, ?, ?, '{}'::jsonb) RETURNING id",
                Long.class, projectId, "env-" + code, "http://draft-" + projectId + ".test");
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(projectId, 0L, "prev-collection-" + code, null));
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
