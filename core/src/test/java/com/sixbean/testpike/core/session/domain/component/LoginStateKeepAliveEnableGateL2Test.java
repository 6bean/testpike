package com.sixbean.testpike.core.session.domain.component;

import com.sun.net.httpserver.HttpServer;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.session.api.dto.LoginStateInput;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the keep-alive enable door (design ruling section 5).
 *
 * <p>Posture mirrors the keep-alive round test: real dev DB, real HTTP
 * transport against a loopback stand-in target, scheduler shell off.
 * The stand-in distinguishes the material round from the material-free
 * round by the presence of the Authorization header, so the double
 * pre-check runs through the same transport the scheduler will use.
 *
 * <p>Pinned outcomes: a protected resource enables the row and stamps it;
 * a login-exempt address (2xx both ways) is refused; rejected material is
 * refused AND voids the row through the single writeback door; a 2xx
 * login shell shown to the material round is the same refusal family;
 * an unreachable target is refused WITHOUT touching the verified status;
 * an UNKNOWN answer enables with a note; an out-of-range interval and a
 * missing address are refused before any outbound request; and a manual
 * disable flips the switch with zero traffic and clears the stop reason.
 */
@SpringBootTest(classes = CoreApplication.class,
        properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LoginStateKeepAliveEnableGateL2Test {

    private static final String TOKEN_VALUE = "ka-en-tok-9d3e-47b2";
    private static final String DEAD_URL = "http://127.0.0.1:1/ka/en/unreachable";

    private static long project;
    private static String base;
    private static HttpServer server;

    private static final AtomicInteger PROTECTED_HITS = new AtomicInteger();
    private static final AtomicInteger PUBLIC_HITS = new AtomicInteger();
    private static final AtomicInteger DENIED_HITS = new AtomicInteger();
    private static final AtomicInteger SHELL_MATERIAL_HITS = new AtomicInteger();
    private static final AtomicInteger WEIRD_HITS = new AtomicInteger();
    private static final AtomicInteger SHELL_ANON_HITS = new AtomicInteger();
    private static final AtomicInteger POST_HITS = new AtomicInteger();
    private static final java.util.List<String> POST_BODIES =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static final java.util.List<String> POST_CONTENT_TYPES =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    @Autowired LoginStateKeepAliveEnableGate gate;
    @Autowired LoginStateService loginStateService;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void setUp() throws Exception {
        project = jdbc.queryForObject(
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1) RETURNING id",
                Long.class, "ka-en-" + System.nanoTime(), "kaen" + System.nanoTime());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ka/en/protected", exchange -> {
            PROTECTED_HITS.incrementAndGet();
            boolean withMaterial = exchange.getRequestHeaders().getFirst("Authorization") != null;
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            if (withMaterial) {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(401, -1);
            }
            exchange.close();
        });
        server.createContext("/ka/en/public", exchange -> {
            PUBLIC_HITS.incrementAndGet();
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ka/en/denied", exchange -> {
            DENIED_HITS.incrementAndGet();
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        server.createContext("/ka/en/shell-material", exchange -> {
            SHELL_MATERIAL_HITS.incrementAndGet();
            byte[] body = ("<html><head><title>Login</title></head>"
                    + "<body><input type=\"password\" id=\"pwd\"></body></html>")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ka/en/weird", exchange -> {
            WEIRD_HITS.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.createContext("/ka/en/shell-anon", exchange -> {
            SHELL_ANON_HITS.incrementAndGet();
            boolean withMaterial = exchange.getRequestHeaders().getFirst("Authorization") != null;
            byte[] ok = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            byte[] shell = ("<html><head><title>Login</title></head>"
                    + "<body><input type=\"password\" id=\"pwd\"></body></html>")
                    .getBytes(StandardCharsets.UTF_8);
            if (withMaterial) {
                exchange.sendResponseHeaders(200, ok.length);
                exchange.getResponseBody().write(ok);
            } else {
                exchange.sendResponseHeaders(200, shell.length);
                exchange.getResponseBody().write(shell);
            }
            exchange.close();
        });
        // Request-shape echo endpoint: the material round answers 200, the
        // material-free round 401, both bodies recorded for the double
        // dispatch assertion.
        server.createContext("/ka/en/protectedpost", exchange -> {
            POST_HITS.incrementAndGet();
            POST_BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            POST_CONTENT_TYPES.add(exchange.getRequestHeaders().getFirst("Content-Type"));
            boolean withMaterial = exchange.getRequestHeaders().getFirst("Authorization") != null;
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            if (withMaterial) {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(401, -1);
            }
            exchange.close();
        });
        base = KeepAliveFixtureLifecycle.startAndGetBase(server);
    }

    @AfterAll
    void tearDown() {
        KeepAliveFixtureLifecycle.teardownFixture(server, jdbc, project);
    }

    /** Registers a token row; the keep-alive columns stay factory-off. */
    private long row(String name) {
        String credKey = ("ka_en_cred_" + name).replace('-', '_');
        loginStateService.register(project, new LoginStateInput(name, "ka", "保活开启预检行",
                "token", credKey, TOKEN_VALUE, null,
                List.of(base), "L2 enable-gate row"));
        return jdbc.queryForObject(
                "SELECT id FROM tp_login_state WHERE project_id = ? AND state_name = ?",
                Long.class, project, name);
    }

    private void presetUrl(long id, String url) {
        jdbc.update("UPDATE tp_login_state SET keepalive_url = ? WHERE id = ?", url, id);
    }

    private int enabledOf(long id) {
        return jdbc.queryForObject("SELECT keepalive_enabled FROM tp_login_state WHERE id = ?",
                Integer.class, id);
    }

    private int statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM tp_login_state WHERE id = ?", Integer.class, id);
    }

    private String verdictOf(long id) {
        return jdbc.queryForObject(
                "SELECT last_keepalive_verdict FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private String stopReasonOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_stop_reason FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private String remarkOf(long id) {
        return jdbc.queryForObject(
                "SELECT remark FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private Integer intervalOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_interval_minutes FROM tp_login_state WHERE id = ?", Integer.class, id);
    }

    private String urlOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_url FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private String methodOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_method FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private String bodyOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_body_template FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private int frameCount(long id) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM tp_ai_task_event WHERE job_kind = 'login-state-keepalive'"
                        + " AND job_ref = ?", Integer.class, String.valueOf(id));
    }

    private static int totalHits() {
        return PROTECTED_HITS.get() + PUBLIC_HITS.get() + DENIED_HITS.get()
                + SHELL_MATERIAL_HITS.get() + WEIRD_HITS.get() + SHELL_ANON_HITS.get();
    }

    /**
     * Every refusal of this door must name the row's Keep-alive door - the only
     * place the address can be entered - instead of the edit dialog, which
     * carries no keep-alive field (three-element error rule: cause, real entry,
     * one-step remedy).
     */
    private static void assertPointsAtTheKeepAliveDoor(ServiceException refused) {
        String message = refused.getMessage();
        assertTrue(message.contains("Keep-alive on this row"), message);
        assertNotNull(refused.getMessageKey(), message);
    }

    @Test
    void protected_resource_passes_precheck_and_enables_the_row() {
        long id = row("gate-protected");
        gate.apply(id, true, base + "/ka/en/protected", 15);
        assertEquals(1, enabledOf(id), "pre-check passed must flip the switch");
        assertEquals("VALID", verdictOf(id));
        assertEquals(15, intervalOf(id));
        assertNull(stopReasonOf(id));
        assertEquals(1, statusOf(id), "an enabled door must not void the row");
        assertTrue(frameCount(id) >= 1, "enable transition writes one frame");
    }

    @Test
    void login_exempt_address_is_refused_without_touching_the_row() {
        long id = row("gate-public");
        int hits = totalHits();
        int frames = frameCount(id);
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/public", null));
        assertTrue(refused.getMessage().contains("does not check the login session"), refused.getMessage());
        assertEquals("sessionState.keepaliveTargetPublic", refused.getMessageKey());
        assertPointsAtTheKeepAliveDoor(refused);
        assertEquals(0, enabledOf(id));
        assertNull(verdictOf(id));
        assertEquals(hits + 2, totalHits(), "both rounds must have run");
        assertEquals(frames, frameCount(id), "a refusal is not a transition");
        String reason = stopReasonOf(id);
        assertNotNull(reason, "a refused enable must leave its cause on the row (R63 three elements)");
        assertTrue(reason.contains("不校验登录态"), reason);
    }

    @Test
    void rejected_material_refuses_enable_and_voids_the_row() {
        long id = row("gate-denied");
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/denied", null));
        assertTrue(refused.getMessage().contains("会话材料被目标拒绝"), refused.getMessage());
        assertTrue(refused.getMessage().contains("重新采集"), refused.getMessage());
        assertEquals("sessionState.keepaliveMaterialRejected", refused.getMessageKey());
        assertEquals(0, enabledOf(id));
        assertEquals(0, statusOf(id), "EXPIRED evidence rides the single writeback door");
        String reason = stopReasonOf(id);
        assertNotNull(reason, "a refused enable must leave its cause on the row (R63 three elements)");
        assertTrue(reason.contains("保活没有开启"), reason);
        assertTrue(reason.contains("重新采集"), reason);
        assertEquals("L2 enable-gate row", remarkOf(id),
                "machine wording never overwrites the operator's own remark");
    }

    @Test
    void login_shell_shown_to_the_material_round_refuses_and_voids_the_row() {
        long id = row("gate-shellmat");
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/shell-material", null));
        assertTrue(refused.getMessage().contains("会话材料被目标拒绝"), refused.getMessage());
        assertEquals("sessionState.keepaliveMaterialRejected", refused.getMessageKey());
        assertEquals(0, enabledOf(id));
        assertEquals(0, statusOf(id));
    }

    @Test
    void unreachable_target_refuses_enable_without_voiding_the_row() {
        long id = row("gate-dead");
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, DEAD_URL, null));
        assertTrue(refused.getMessage().contains("could not reach the target"), refused.getMessage());
        assertEquals("sessionState.keepaliveTargetUnreachable", refused.getMessageKey());
        assertPointsAtTheKeepAliveDoor(refused);
        assertEquals(0, enabledOf(id));
        assertEquals(1, statusOf(id), "unreachable is not rejection evidence (D1)");
        String reason = stopReasonOf(id);
        assertNotNull(reason, "a refused enable must leave its cause on the row (R63 three elements)");
        assertTrue(reason.contains("没能连上目标"), reason);
    }

    @Test
    void unknown_answer_enables_with_a_note_and_skips_the_material_free_round() {
        long id = row("gate-weird");
        int hits = WEIRD_HITS.get();
        gate.apply(id, true, base + "/ka/en/weird", null);
        assertEquals(1, enabledOf(id));
        assertEquals("UNKNOWN", verdictOf(id));
        assertEquals(hits + 1, WEIRD_HITS.get(), "second round is pointless for UNKNOWN");
        assertTrue(frameCount(id) >= 1);
    }

    @Test
    void anonymous_login_shell_counts_as_protected_and_enables() {
        long id = row("gate-shellanon");
        int hits = SHELL_ANON_HITS.get();
        gate.apply(id, true, base + "/ka/en/shell-anon", null);
        assertEquals(1, enabledOf(id));
        assertEquals("VALID", verdictOf(id));
        assertEquals(hits + 2, SHELL_ANON_HITS.get(), "material + material-free rounds");
    }

    @Test
    void out_of_range_interval_is_refused_before_any_traffic() {
        long id = row("gate-range");
        int hits = totalHits();
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/protected", 2));
        assertTrue(refused.getMessage().contains("5~1440"), refused.getMessage());
        assertEquals("sessionState.keepaliveIntervalOutOfRange", refused.getMessageKey());
        assertPointsAtTheKeepAliveDoor(refused);
        assertEquals(0, enabledOf(id));
        assertEquals(hits, totalHits(), "validation must short-circuit before probing");
    }

    @Test
    void missing_url_is_refused_with_a_named_remedy() {
        long id = row("gate-nourl");
        int hits = totalHits();
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, null, null));
        assertTrue(refused.getMessage().contains("no keep-alive address"), refused.getMessage());
        assertEquals("sessionState.keepaliveAddressMissing", refused.getMessageKey());
        assertPointsAtTheKeepAliveDoor(refused);
        assertEquals(0, enabledOf(id));
        assertEquals(hits, totalHits());
    }

    @Test
    void stored_url_is_used_when_the_request_omits_one() {
        long id = row("gate-stored");
        presetUrl(id, base + "/ka/en/protected");
        gate.apply(id, true, null, 30);
        assertEquals(1, enabledOf(id));
        assertEquals("VALID", verdictOf(id));
        assertEquals(30, intervalOf(id));
    }

    @Test
    void manual_disable_flips_the_switch_with_zero_traffic_and_clears_the_reason() {
        long id = row("gate-disable");
        gate.apply(id, true, base + "/ka/en/protected", null);
        jdbc.update("UPDATE tp_login_state SET keepalive_stop_reason = '旧停因' WHERE id = ?", id);
        int hits = totalHits();
        int frames = frameCount(id);
        gate.apply(id, false, null, null);
        assertEquals(0, enabledOf(id));
        assertNull(stopReasonOf(id));
        assertEquals(hits, totalHits(), "disable never probes");
        assertTrue(frameCount(id) > frames, "disable transition writes one frame");
    }

    @Test
    void disable_saves_the_address_and_interval_while_staying_off() {
        long id = row("gate-disable-save");
        gate.apply(id, true, base + "/ka/en/protected", 30);
        int hits = totalHits();
        gate.apply(id, false, base + "/ka/en/other", 45);
        assertEquals(0, enabledOf(id), "switch stays off");
        assertEquals(base + "/ka/en/other", urlOf(id), "typed address must not be dropped");
        assertEquals(45, intervalOf(id), "typed interval must not be dropped");
        assertEquals(hits, totalHits(), "closing never probes the target");
        assertNull(stopReasonOf(id));
    }

    @Test
    void disable_saves_the_request_shape_while_staying_off() {
        long id = row("gate-disable-shape");
        gate.apply(id, true, base + "/ka/en/protected", 30);
        int hits = totalHits();
        gate.apply(id, false, base + "/ka/en/protected", 30, " post ", "{\"action\":\"ping\"}");
        assertEquals(0, enabledOf(id), "switch stays off");
        assertEquals("POST", methodOf(id), "the selected verb is saved case-normalised");
        assertEquals("{\"action\":\"ping\"}", bodyOf(id), "the body template is saved as typed");
        assertEquals(hits, totalHits(), "closing never probes the target");
    }

    @Test
    void get_round_keeps_no_body_template() {
        long id = row("gate-get-shape");
        gate.apply(id, false, base + "/ka/en/other", 20, "GET", "{\"action\":\"ping\"}");
        assertEquals("GET", methodOf(id), "the verb is saved");
        assertNull(bodyOf(id), "a GET round carries no body, so a stale template is dropped");
    }

    @Test
    void omitted_request_shape_lands_as_bare_get() {
        long id = row("gate-shape-default");
        gate.apply(id, false, base + "/ka/en/other", 25);
        assertEquals("GET", methodOf(id), "an omitted verb keeps the historical GET");
        assertNull(bodyOf(id));
    }

    @Test
    void disable_refuses_a_non_http_address_naming_the_input_and_the_real_entry() {
        long id = row("gate-disable-badurl");
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, false, "example.com/api/me", null));
        assertTrue(refused.getMessage().contains("example.com/api/me"), refused.getMessage());
        assertTrue(refused.getMessage().contains("http://"), refused.getMessage());
        assertEquals("sessionState.keepaliveAddressInvalid", refused.getMessageKey());
        assertEquals(1, refused.getParams().length);
        assertEquals("example.com/api/me", refused.getParams()[0]);
        assertEquals(0, enabledOf(id));
    }

    @Test
    void disable_persists_the_authored_rule_for_the_reopened_dialog() {
        long id = row("gate-disable-rule");
        gate.apply(id, true, base + "/ka/en/protected", 30);
        String custom = "{\"onMatch\":\"alive\",\"rows\":[{\"type\":\"status\",\"op\":\"eq\",\"expect\":[200]}]}";
        gate.apply(id, false, base + "/ka/en/protected", 30, "GET", null, custom);
        assertEquals(0, enabledOf(id), "switch stays off");
        assertSameJson(custom, ruleOf(id),
                "an authored rule saved while the switch is off must read back identical (R88: "
                        + "the dialog reopens with what the operator saved, not a silent drop)");
    }

    @Test
    void disable_without_a_typed_rule_keeps_the_stored_rule_untouched() {
        long id = row("gate-disable-keep-rule");
        String stored = "{\"onMatch\":\"expired\",\"rows\":[{\"type\":\"bodyText\",\"op\":\"contains\",\"expect\":\"re-login\"}]}";
        jdbc.update("UPDATE tp_login_state SET keepalive_expiry_rule = ?::jsonb WHERE id = ?", stored, id);
        gate.apply(id, false, base + "/ka/en/other", 20, "GET", null, null);
        assertEquals(0, enabledOf(id));
        assertSameJson(stored, ruleOf(id),
                "closing the switch with no rule in the payload must never overwrite what is stored "
                        + "with the shipped preset (legacy callers send no rule field)");
    }

    /** Reads the JSON column back as text for tree comparison. */
    private String ruleOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_expiry_rule::text FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private static void assertSameJson(String expected, String actual, String message) {
        try {
            com.fasterxml.jackson.databind.JsonNode want =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(expected);
            com.fasterxml.jackson.databind.JsonNode got = actual == null
                    ? null : new com.fasterxml.jackson.databind.ObjectMapper().readTree(actual);
            assertTrue(want.equals(got), message + " (want=" + expected + ", got=" + actual + ")");
        } catch (com.fasterxml.jackson.core.JsonProcessingException broken) {
            throw new AssertionError("fixture or column is not valid JSON: " + broken.getMessage(), broken);
        }
    }

    @Test
    void post_enable_runs_two_identical_post_rounds_and_saves_the_shape() {
        long id = row("gate-post-shape");
        String template = "{\"refresh\":\"{{CRED:ka_en_cred_gate_post_shape}}\"}";
        gate.apply(id, true, base + "/ka/en/protectedpost", 30, "POST", template);
        assertEquals(2, POST_HITS.get(),
                "the enable pre-check sends the same request twice (with and without material)");
        String filled = "{\"refresh\":\"" + TOKEN_VALUE + "\"}";
        assertEquals(filled, POST_BODIES.get(0), "the body template is filled from the vault before sending");
        assertEquals(filled, POST_BODIES.get(1), "both rounds carry the identical request shape");
        assertEquals("application/json", POST_CONTENT_TYPES.get(0));
        assertEquals(1, enabledOf(id));
        assertEquals("POST", methodOf(id));
        assertEquals(template, bodyOf(id), "only the template is stored, never the filled body");
        assertEquals("VALID", verdictOf(id));
    }

    @Test
    void unsupported_verb_is_refused_before_any_traffic() {
        long id = row("gate-bad-verb");
        int before = totalHits() + POST_HITS.get();
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/protected", 20, "DELETE", null));
        assertTrue(refused.getMessage().contains("DELETE"), refused.getMessage());
        assertEquals("sessionState.keepaliveMethodUnsupported", refused.getMessageKey());
        assertEquals(before, totalHits() + POST_HITS.get(), "an illegal verb never reaches the target");
        assertEquals(0, enabledOf(id));
    }

    @Test
    void non_idempotent_verb_below_the_floor_is_refused() {
        long id = row("gate-post-floor");
        int before = POST_HITS.get();
        ServiceException refused = assertThrows(ServiceException.class,
                () -> gate.apply(id, true, base + "/ka/en/protectedpost", 10, "POST", null));
        assertTrue(refused.getMessage().contains("30"), refused.getMessage());
        assertEquals("sessionState.keepaliveIntervalBelowFloor", refused.getMessageKey());
        assertEquals(before, POST_HITS.get());
        assertEquals(0, enabledOf(id));
    }

    @Test
    void idempotent_get_below_the_floor_still_passes() {
        long id = row("gate-get-floor");
        gate.apply(id, true, base + "/ka/en/protected", 10, "GET", null);
        assertEquals(1, enabledOf(id));
        assertEquals("GET", methodOf(id));
    }
}
