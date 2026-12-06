package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.apitest.domain.service.ApiCollectionService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRequestService;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pre-dispatch template-variable gate: a request whose {@code {{ENV:key}}} or
 * {@code {{DATA:key}}} reference has no source in the selected environment or
 * its data pool is refused before the envelope is built, and the refusal names
 * the token plus the entry that repairs it.
 * <p>The defect this pins: the assembly pass folds known keys and leaves unknown
 * ones as literal placeholders, so the run was dispatched and failed inside the
 * executor with no visible cause on the run row.
 * <p>Real dev database, zero mocks; fixture-owned rows cleaned in finally.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiTemplateVariableGateTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private ApiRunService apiRunService;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private com.sixbean.testpike.core.config.domain.component.ConfigCipher configCipher;

    @Test
    void undefined_environment_key_refuses_the_run_before_dispatch() {
        Fixture f = createFixture("envmiss");
        try {
            long requestId = newRequest(f, "GET", "/api/v1/orders",
                    "[{\"name\":\"X-Env\",\"value\":\"{{ENV:HOST}}\"}]", null);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.create(1L, new RunCreateInput(requestId, f.envId())));
            assertTrue(ex.getMessage().contains("{{ENV:HOST}}"),
                    "the refusal must name the token, got: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("环境配置"),
                    "the refusal must point at the environment entry, got: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("HOST"),
                    "the refusal must name the closest defined key as a candidate, got: " + ex.getMessage());
            assertEquals(0, countExecTasks(f.projectId()),
                    "no envelope may reach the executor queue when the key is undefined");
            assertEquals(0, countRunRows(f.collectionId()),
                    "the run row must roll back with the refusal, not park at pending");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void defined_environment_key_dispatches_and_lands_in_the_envelope() {
        Fixture f = createFixture("envhit");
        try {
            jdbc.update("UPDATE tp_project_env SET config_json = "
                            + "'{\"params\":{\"HOST\":\"http://orders.test\"}}'::jsonb WHERE id = ?",
                    f.envId());
            long requestId = newRequest(f, "GET", "/api/v1/orders",
                    "[{\"name\":\"X-Env\",\"value\":\"{{ENV:HOST}}\"}]", null);
            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode envelope = latestEnvelope(f.projectId());
            assertEquals("http://orders.test", envelope.path("envVars").path("HOST").asText(),
                    "a defined key must reach the envelope, got: " + envelope.path("envVars"));
        } finally {
            cleanup(f);
        }
    }

    @Test
    void undefined_data_key_refuses_then_dispatches_once_the_pool_item_exists() {
        Fixture f = createFixture("datamiss");
        try {
            jdbc.update("UPDATE tp_project_env SET config_json = "
                    + "'{\"params\":{}}'::jsonb WHERE id = ?", f.envId());
            long requestId = newRequest(f, "POST", "/api/v1/orders",
                    "[]", "{\"brand\":\"{{DATA:BRAND_ID}}\"}");
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.create(1L, new RunCreateInput(requestId, f.envId())));
            assertTrue(ex.getMessage().contains("{{DATA:BRAND_ID}}"),
                    "the refusal must name the token, got: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("造数"),
                    "the refusal must point at the data-pool entry, got: " + ex.getMessage());

            insertPoolItem(f.projectId(), f.envId(), "BRAND_ID", "brand-1");
            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode envelope = latestEnvelope(f.projectId());
            assertEquals("brand-1", envelope.path("dataVars").path("BRAND_ID").asText(),
                    "once the pool item exists the value must ride the envelope, got: "
                            + envelope.path("dataVars"));
        } finally {
            cleanup(f);
        }
    }

    @Test
    void fabricated_prefix_is_refused_before_dispatch() {
        Fixture f = createFixture("fab");
        try {
            long requestId = newRequest(f, "POST", "/api/v1/orders", "[]",
                    "{\"selector\":\"{{UI:login-btn}}\"}");
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> apiRunService.create(1L, new RunCreateInput(requestId, f.envId())));
            assertTrue(ex.getMessage().contains("{{UI:login-btn}}"),
                    "the refusal must name the token, got: " + ex.getMessage());
            assertTrue(ex.getMessage().contains("测绘"),
                    "the guidance must offer the survey-or-anchor route, got: " + ex.getMessage());
            assertEquals(0, countExecTasks(f.projectId()),
                    "a fabricated dialect must never reach the executor queue");
        } finally {
            cleanup(f);
        }
    }

    // ---- fixtures ----------------------------------------------------------

    private record Fixture(long projectId, long envId, long collectionId) {
    }

    private Fixture createFixture(String tag) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String code = "tv" + tag + suffix;
        jdbc.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "tplvar-" + code, code);
        long projectId = jdbc.queryForObject("SELECT id FROM tp_project WHERE code = ?",
                Long.class, code);
        long envId = jdbc.queryForObject("INSERT INTO tp_project_env (project_id, name, base_url, "
                        + "config_json) VALUES (?, ?, ?, '{}'::jsonb) RETURNING id",
                Long.class, projectId, "env-" + code, "http://tplvar-" + projectId + ".test");
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(projectId, 0L, "模板域-" + code, null));
        return new Fixture(projectId, envId, root.id());
    }

    private long newRequest(Fixture f, String method, String urlPath, String headersJson,
                            String bodyText) {
        ApiRequestInfo req = apiRequestService.create(1L, new RequestSaveInput(
                f.collectionId(), "模板变量请求", method, urlPath,
                headersJson, bodyText,
                "{\"type\":\"none\"}", "[{\"type\":\"status\",\"expect\":200}]"));
        return req.id();
    }

    private void insertPoolItem(long projectId, long envId, String name, String plain) {
        String stored = configCipher.isEnabled() ? configCipher.encrypt(plain) : plain;
        jdbc.update("""
                INSERT INTO tp_data_pool_item (project_id, env_id, type, value, value_hash, name, status, created_by)
                VALUES (?, ?, 'string', ?, ?, ?, 1, 1)
                """, projectId, envId, stored, sha256(plain), name);
    }

    private int countExecTasks(long projectId) {
        return jdbc.queryForObject("SELECT count(*) FROM tp_exec_task WHERE project_id = ?",
                Integer.class, projectId);
    }

    private int countRunRows(long collectionId) {
        return jdbc.queryForObject("SELECT count(*) FROM tp_apitest_run WHERE request_id IN "
                + "(SELECT id FROM tp_apitest_request WHERE collection_id = ?)", Integer.class,
                collectionId);
    }

    private JsonNode latestEnvelope(long projectId) {
        try {
            String actionJson = jdbc.queryForObject(
                    "SELECT action_json FROM tp_exec_task WHERE project_id = ? "
                            + "ORDER BY id DESC LIMIT 1", String.class, projectId);
            return MAPPER.readTree(actionJson);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void cleanup(Fixture f) {
        jdbc.update("DELETE FROM tp_exec_task WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_data_pool_item WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_apitest_run WHERE request_id IN "
                + "(SELECT id FROM tp_apitest_request WHERE collection_id = ?)", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_request WHERE collection_id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_collection WHERE id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_project_env WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_project WHERE id = ?", f.projectId());
    }

    private static String sha256(String value) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
