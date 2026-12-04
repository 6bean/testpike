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
import com.sixbean.testpike.core.credential.api.dto.CredentialInput;
import com.sixbean.testpike.core.credential.domain.service.CredentialService;
import com.sixbean.testpike.core.session.api.dto.ExtraAuthRef;
import com.sixbean.testpike.core.session.api.dto.LoginStateInput;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Session-state auth for API test requests: selecting a login state resolves
 * its material through the single-source SessionStateSupport at the dispatch
 * assembly point, so the executor receives concrete headers and never sees the
 * ledger shape.
 * <p>The defect this pins: the legacy auth editor handed out
 * {@code {type:'cookie_set', Cookie: {{CRED:key}}}} style blocks whose stored
 * vault material (capture-entry array or Playwright document) was pasted
 * verbatim into the Cookie header — no {@code name=value} pair, so every
 * protected target answered as anonymous. The fix routes the kind-aware
 * translation through the shared support component (R40 single source), merges
 * the combined-session header list (WM) and lets an explicit request header of
 * the same name win.
 * <p>Real dev database, zero mocks; fixture-owned rows cleaned in finally.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiTestEnvelopeSessionStateAuthTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String COOKIE_LINE = "sid=A3f9c1; theme=dark";

    @Autowired
    private ApiRunService apiRunService;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private CredentialService credentialService;

    @Autowired
    private LoginStateService loginStateService;

    @Autowired
    private JdbcTemplate jdbc;

    private record Fixture(long projectId, long envId, long collectionId) {
    }

    private Fixture createFixture(String tag) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String code = "rq815" + tag + suffix;
        jdbc.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "rq815-" + code, code);
        long projectId = jdbc.queryForObject("SELECT id FROM tp_project WHERE code = ?",
                Long.class, code);
        long envId = jdbc.queryForObject("INSERT INTO tp_project_env (project_id, name, base_url, "
                        + "config_json) VALUES (?, ?, ?, '{}'::jsonb) RETURNING id",
                Long.class, projectId, "env-" + code, "http://state-" + projectId + ".test");
        ApiCollectionInfo root = apiCollectionService.create(1L,
                new CollectionSaveInput(projectId, 0L, "会话域-" + code, null));
        return new Fixture(projectId, envId, root.id());
    }

    private long newRequest(Fixture f, String authJson, String headersJson) {
        ApiRequestInfo req = apiRequestService.create(1L, new RequestSaveInput(
                f.collectionId(), "会话请求", "GET", "/api/v1/orders",
                headersJson, null, authJson, "[]"));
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
        jdbc.update("DELETE FROM tp_login_state WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_credential WHERE project_id = ?", f.projectId());
        jdbc.update("DELETE FROM tp_apitest_run WHERE request_id IN "
                + "(SELECT id FROM tp_apitest_request WHERE collection_id = ?)", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_request WHERE collection_id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_apitest_collection WHERE id = ?", f.collectionId());
        jdbc.update("DELETE FROM tp_project_env WHERE id = ?", f.envId());
        jdbc.update("DELETE FROM tp_project WHERE id = ?", f.projectId());
    }

    @Test
    void cookieLineStateResolvesToCookieHeaderAndEmptyAuthBlock() throws Exception {
        Fixture f = createFixture("kv");
        try {
            loginStateService.register(f.projectId(), new LoginStateInput(
                    "mp", null, null, "cookie_set", "authmp", COOKIE_LINE,
                    null, List.of("https://mp.example"), "session-state fixture"));
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"mp\"}", null);

            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode env = latestEnvelope(f.projectId());

            assertEquals(COOKIE_LINE, env.path("headers").path("Cookie").asText(),
                    "cookie_set material must be replayed as a name=value Cookie line");
            assertTrue(env.path("auth").isObject() && env.path("auth").isEmpty(),
                    "the ledger block is consumed at assembly; the executor sees no auth type");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void storageStatePlaywrightDocumentResolvesToCookieHeader() throws Exception {
        Fixture f = createFixture("st");
        try {
            loginStateService.register(f.projectId(), new LoginStateInput(
                    "mp-doc", null, null, "storage_state", "authdoc",
                    "{\"cookies\":[{\"name\":\"S\",\"value\":\"v1\"}],\"origins\":[]}",
                    null, List.of("https://mp.example"), "session-state fixture"));
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"mp-doc\"}", null);

            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode env = latestEnvelope(f.projectId());

            assertEquals("S=v1", env.path("headers").path("Cookie").asText(),
                    "a Playwright cookie document folds into the Cookie header");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void tokenStateRidesBearerAndCombinedHeadersJoin() throws Exception {
        Fixture f = createFixture("tok");
        String secret = "tk" + "-value-815";
        String apiKey = "ak" + "-value-815";
        try {
            credentialService.create(f.projectId(),
                    new CredentialInput("登录令牌", "authtok", secret, null));
            credentialService.create(f.projectId(),
                    new CredentialInput("附加密钥", "apikey", apiKey, null));
            loginStateService.register(f.projectId(), new LoginStateInput(
                    "mp-token", null, null, "token", "authtok", secret,
                    null, List.of("https://mp.example"), "session-state fixture",
                    List.of(new ExtraAuthRef("apikey", "header", "X-API-KEY", null))));
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"mp-token\"}", null);

            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode env = latestEnvelope(f.projectId());

            assertEquals("Bearer " + secret, env.path("headers").path("Authorization").asText(),
                    "token kind rides as Authorization Bearer");
            assertEquals(apiKey, env.path("headers").path("X-API-KEY").asText(),
                    "combined-session headers ride alongside the primary header");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void requestOwnCookieHeaderWinsOverStateMaterial() throws Exception {
        Fixture f = createFixture("win");
        try {
            loginStateService.register(f.projectId(), new LoginStateInput(
                    "mp", null, null, "cookie_set", "authmp", COOKIE_LINE,
                    null, List.of("https://mp.example"), "session-state fixture"));
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"mp\"}",
                    "[{\"name\":\"Cookie\",\"value\":\"manual=1\"}]");

            apiRunService.create(1L, new RunCreateInput(requestId, f.envId()));
            JsonNode env = latestEnvelope(f.projectId());

            assertEquals("manual=1", env.path("headers").path("Cookie").asText(),
                    "an explicit request header of the same name wins");
        } finally {
            cleanup(f);
        }
    }

    @Test
    void missingStateNameFailsSaveWithRemedy() {
        Fixture f = createFixture("miss");
        try {
            ServiceException refused = assertThrows(ServiceException.class, () ->
                    newRequest(f, "{\"type\":\"session-state\"}", null));
            assertTrue(refused.getMessage().contains("登录态"),
                    "save gate must name the missing selector: " + refused.getMessage());
        } finally {
            cleanup(f);
        }
    }

    @Test
    void unknownStateNameFailsDispatchWithLedgerRemedy() {
        Fixture f = createFixture("unk");
        try {
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"never-registered\"}", null);
            ServiceException refused = assertThrows(ServiceException.class, () ->
                    apiRunService.create(1L, new RunCreateInput(requestId, f.envId())));
            assertTrue(refused.getMessage().contains("登录态账本"),
                    "unknown state must point at the ledger door: " + refused.getMessage());
        } finally {
            cleanup(f);
        }
    }

    @Test
    void expiredStateRefusesDispatchWithStableKey() {
        Fixture f = createFixture("exp");
        try {
            loginStateService.register(f.projectId(), new LoginStateInput(
                    "mp-exp", null, null, "cookie_set", "authexp", COOKIE_LINE,
                    null, List.of("https://mp.example"), "session-state fixture"));
            jdbc.update("UPDATE tp_login_state SET expires_at = now() - interval '1 hour'"
                    + " WHERE project_id = ? AND state_name = ?", f.projectId(), "mp-exp");
            long requestId = newRequest(f,
                    "{\"type\":\"session-state\",\"state\":\"mp-exp\"}", null);

            ServiceException refused = assertThrows(ServiceException.class, () ->
                    apiRunService.create(1L, new RunCreateInput(requestId, f.envId())));

            assertEquals("apitest.run.login_state_expired", refused.getMessageKey());
            assertEquals(2, refused.getParams().length,
                    "the sentence names the state and its expiry moment");
            assertEquals("mp-exp", String.valueOf(refused.getParams()[0]));
        } finally {
            cleanup(f);
        }
    }
}
