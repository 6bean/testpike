package com.sixbean.testpike.core.session.domain.component;

import com.sun.net.httpserver.HttpServer;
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

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the login-state ledger keep-alive round (XC batch).
 *
 * <p>Posture: real dev DB, real HTTP transport against a loopback
 * stand-in target (the JDK server IS the target - nothing about the
 * platform is faked). The scheduler shell is switched off for the whole
 * class (testpike.scheduling.enabled=false) so only the explicit
 * {@link LoginStateKeepAliveRunner#runRound()} calls under test touch
 * the ledger rows.
 *
 * <p>Assertions pin the scenario matrix of the design ruling:
 * VALID keeps the row alive and zeroes the streak; every EXPIRED
 * evidence shape (401 / 2xx login shell / 3xx login bounce) double-stops
 * the row (status=0 AND keepalive off AND a stop reason); UNKNOWN/FAILED
 * ride the counting channel only - the row stays enabled and verified,
 * the streak grows with exponential backoff capped at 4x, and a fresh
 * round must not re-fire before the backed-off window elapses; reaching
 * the fail-streak bound stops the keep-alive WITHOUT touching status;
 * rows past their absolute expiry or manually disabled see zero
 * outbound requests; the global hot switch parks the whole round; and
 * every round lands one frame so the execution history shows the
 * real cadence (stop transitions keep their dedicated frame).
 */
@SpringBootTest(classes = CoreApplication.class,
        properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LoginStateKeepAliveRunnerL2Test {

    private static final String TOKEN_VALUE = "ka-tok-4c1d-88af";
    private static final String GLOBAL_ENABLED_KEY = "session.keepalive.enabled";

    private static long project;
    private static String base;
    private static HttpServer server;

    private static final AtomicInteger LIVE_HITS = new AtomicInteger();
    private static final AtomicInteger DENIED_HITS = new AtomicInteger();
    private static final AtomicInteger SHELL_HITS = new AtomicInteger();
    private static final AtomicInteger BOUNCE_HITS = new AtomicInteger();
    private static final AtomicInteger WEIRD_HITS = new AtomicInteger();
    private static final AtomicInteger SHAPE_HITS = new AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicReference<String> SHAPE_METHOD =
            new java.util.concurrent.atomic.AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicReference<String> SHAPE_BODY =
            new java.util.concurrent.atomic.AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicReference<String> SHAPE_CONTENT_TYPE =
            new java.util.concurrent.atomic.AtomicReference<>();

    @Autowired LoginStateKeepAliveRunner runner;
    @Autowired LoginStateService loginStateService;
    @Autowired com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder configCache;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void setUp() throws Exception {
        project = jdbc.queryForObject(
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1) RETURNING id",
                Long.class, "ka-xc-" + System.nanoTime(), "kax" + System.nanoTime());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ka/live", exchange -> {
            LIVE_HITS.incrementAndGet();
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ka/denied", exchange -> {
            DENIED_HITS.incrementAndGet();
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        server.createContext("/ka/shell", exchange -> {
            SHELL_HITS.incrementAndGet();
            byte[] body = ("<html><head><title>Login</title></head>"
                    + "<body><input type=\"password\" id=\"pwd\"></body></html>")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ka/bounce", exchange -> {
            BOUNCE_HITS.incrementAndGet();
            exchange.getResponseHeaders().add("Location", base + "/login?next=ka");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/ka/weird", exchange -> {
            WEIRD_HITS.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        // 200 envelope that explicitly says the token expired: the shipped preset's
        // bodyText row must read it as expiry (the reported false-green case).
        server.createContext("/ka/expiry-word", exchange -> {
            byte[] body = ("{\"code\":\"401\",\"message\":\"令牌已过期或验证不正确\"}") // no-cjk-keep: fixture mirrors the target's real expiry envelope
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        // Echo endpoint: records verb / body / content type, then answers 200.
        server.createContext("/ka/shape", exchange -> {
            SHAPE_HITS.incrementAndGet();
            SHAPE_METHOD.set(exchange.getRequestMethod());
            SHAPE_CONTENT_TYPE.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            SHAPE_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        base = KeepAliveFixtureLifecycle.startAndGetBase(server);
    }

    @AfterAll
    void tearDown() {
        KeepAliveFixtureLifecycle.teardownFixture(server, jdbc, project);
        jdbc.update("UPDATE tp_sys_config SET config_value = '1' WHERE config_key = ?", GLOBAL_ENABLED_KEY);
    }

    /** Registers a token row with keep-alive columns preset to a due state. */
    private long keepAliveRow(String name, String url) {
        loginStateService.register(project, new LoginStateInput(name, "ka", "保活行",
                "token", "ka_cred_" + name, TOKEN_VALUE, null,
                List.of(base), "L2 keep-alive row"));
        Long id = jdbc.queryForObject(
                "SELECT id FROM tp_login_state WHERE project_id = ? AND state_name = ?",
                Long.class, project, name);
        jdbc.update("UPDATE tp_login_state SET keepalive_enabled = 1, keepalive_url = ? WHERE id = ?",
                url, id);
        return id;
    }

    /** Make the row due again: the due window would otherwise space rounds apart. */
    private void forceDue(long id) {
        jdbc.update("UPDATE tp_login_state SET last_keepalive_at = NULL WHERE id = ?", id);
    }

    /** The bound the runner reads (config default, hot-updatable in production). */
    private int governanceMaxStreak() {
        try {
            String raw = jdbc.queryForObject(
                    "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                    String.class, "session.keepalive.max-fail-streak");
            return raw == null || raw.isBlank() ? 6 : Integer.parseInt(raw.trim());
        } catch (RuntimeException unset) {
            // No override row in this fixture: the shipped default is the bound.
            return 6;
        }
    }

    private String verdictOf(long id) {
        return jdbc.queryForObject(
                "SELECT last_keepalive_verdict FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private int streakOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_fail_streak FROM tp_login_state WHERE id = ?", Integer.class, id);
    }

    private int enabledOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_enabled FROM tp_login_state WHERE id = ?", Integer.class, id);
    }

    private int statusOf(long id) {
        return jdbc.queryForObject(
                "SELECT status FROM tp_login_state WHERE id = ?", Integer.class, id);
    }

    private String stopReasonOf(long id) {
        return jdbc.queryForObject(
                "SELECT keepalive_stop_reason FROM tp_login_state WHERE id = ?", String.class, id);
    }

    private int frameCount(long id) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM tp_ai_task_event WHERE job_kind = 'login-state-keepalive' AND job_ref = ?",
                Integer.class, String.valueOf(id));
    }

    @Test
    void valid_round_keeps_row_alive_and_clears_streak() {
        long id = keepAliveRow("ka_valid", base + "/ka/live");
        jdbc.update("UPDATE tp_login_state SET keepalive_fail_streak = 3 WHERE id = ?", id);

        int processed = runner.runRound();
        assertTrue(processed >= 1);
        assertEquals("VALID", verdictOf(id));
        assertEquals(0, streakOf(id));
        assertEquals(1, enabledOf(id));
        assertEquals(1, statusOf(id));
        assertNotNull(jdbc.queryForObject(
                "SELECT last_keepalive_at FROM tp_login_state WHERE id = ?",
                java.sql.Timestamp.class, id));
        assertNull(stopReasonOf(id));
        // every round lands exactly one frame, so the execution history shows the real
        // cadence instead of looking like the schedule never ran
        assertEquals(1, frameCount(id));
    }

    @Test
    void expired_401_counts_first_and_double_stops_only_at_the_bound() {
        long id = keepAliveRow("ka_401", base + "/ka/denied");
        int before = DENIED_HITS.get();
        int bound = governanceMaxStreak();

        // One refusal is evidence, not a verdict: the row keeps polling, its login
        // status is untouched, and the streak records how many rounds said no.
        forceDue(id);
        runner.runRound();
        assertEquals(before + 1, DENIED_HITS.get());
        assertEquals("EXPIRED", verdictOf(id));
        assertEquals(1, streakOf(id));
        assertEquals(1, statusOf(id), "one refusal must not flip the row invalid");
        assertEquals(1, enabledOf(id), "one refusal must not park the keep-alive");

        // Reaching the bound is what flips the row and parks the switch.
        for (int round = 2; round <= bound; round++) {
            forceDue(id);
            runner.runRound();
        }
        assertEquals("EXPIRED", verdictOf(id));
        assertEquals(0, statusOf(id), "the bound must mark the row verified-invalid");
        assertEquals(0, enabledOf(id), "the bound must stop the keep-alive (double stop)");
        assertNotNull(stopReasonOf(id), "stop reason must name the cause and the remedy path");
        assertTrue(frameCount(id) >= 1, "a stop transition writes a replay frame");
    }

    @Test
    void expired_2xx_login_shell_double_stops_at_the_bound() {
        long id = keepAliveRow("ka_shell", base + "/ka/shell");
        int bound = governanceMaxStreak();
        forceDue(id);
        runner.runRound();
        assertEquals("EXPIRED", verdictOf(id));
        assertEquals(1, enabledOf(id), "a single login-shell answer keeps the switch on");
        for (int round = 2; round <= bound; round++) {
            forceDue(id);
            runner.runRound();
        }
        assertEquals(0, statusOf(id));
        assertEquals(0, enabledOf(id));
    }

    @Test
    void expired_3xx_login_bounce_double_stops_at_the_bound() {
        long id = keepAliveRow("ka_bounce", base + "/ka/bounce");
        int bound = governanceMaxStreak();
        forceDue(id);
        runner.runRound();
        assertEquals("EXPIRED", verdictOf(id));
        assertEquals(1, enabledOf(id));
        for (int round = 2; round <= bound; round++) {
            forceDue(id);
            runner.runRound();
        }
        assertEquals(0, enabledOf(id));
    }

    @Test
    void unknown_5xx_counts_and_backs_off_without_touching_status() {
        long id = keepAliveRow("ka_unknown", base + "/ka/weird");
        int before = WEIRD_HITS.get();

        runner.runRound();
        assertEquals(before + 1, WEIRD_HITS.get());
        assertEquals("UNKNOWN", verdictOf(id));
        assertEquals(1, streakOf(id));
        assertEquals(1, statusOf(id), "UNKNOWN is not evidence of rejection - the row stays verified");
        assertEquals(1, enabledOf(id));

        // backed-off window (2x the interval) must park an immediate re-run
        int hits = WEIRD_HITS.get();
        runner.runRound();
        assertEquals(hits, WEIRD_HITS.get(), "row just run must not be due again before the backoff window");
        assertEquals(1, streakOf(id));
    }

    @Test
    void failed_transport_shares_the_counting_channel_and_never_voids_the_row() {
        long id = keepAliveRow("ka_failed", "http://127.0.0.1:1/unreachable");
        runner.runRound();
        assertEquals("FAILED", verdictOf(id));
        assertEquals(1, streakOf(id));
        assertEquals(1, statusOf(id), "unreachable is not a rejection - self-adjudication D1: never void");
        assertEquals(1, enabledOf(id));
    }

    @Test
    void fail_streak_reaching_the_bound_parks_keepalive_but_keeps_status() {
        long id = keepAliveRow("ka_bound", base + "/ka/weird");
        jdbc.update("UPDATE tp_login_state SET keepalive_fail_streak = 5 WHERE id = ?", id);

        runner.runRound();
        assertEquals("UNKNOWN", verdictOf(id));
        assertEquals(6, streakOf(id));
        assertEquals(0, enabledOf(id), "streak bound must stop the keep-alive");
        assertEquals(1, statusOf(id), "the circuit stop must NOT void the login state itself");
        assertNotNull(stopReasonOf(id));
        assertTrue(frameCount(id) >= 1);
    }

    @Test
    void absolute_expiry_and_disabled_rows_see_zero_outbound() {
        long live = LIVE_HITS.get();
        long expiredRow = keepAliveRow("ka_abs_expiry", base + "/ka/live");
        jdbc.update("UPDATE tp_login_state SET expires_at = now() - interval '1 hour' WHERE id = ?",
                expiredRow);
        long disabledRow = keepAliveRow("ka_status_off", base + "/ka/live");
        jdbc.update("UPDATE tp_login_state SET status = 0 WHERE id = ?", disabledRow);

        runner.runRound();
        assertEquals(live, LIVE_HITS.get(), "expired and disabled rows must not fire any request");
        assertNull(jdbc.queryForObject(
                "SELECT last_keepalive_at FROM tp_login_state WHERE id = ?",
                java.sql.Timestamp.class, expiredRow));
    }

    @Test
    void global_hot_switch_parks_the_whole_round() {
        long id = keepAliveRow("ka_gate", base + "/ka/live");
        // The hot read path is the config cache single source (getValue
        // serves it first), so the test flips the gate through the same
        // holder the runtime doors write - a raw SQL update would leave a
        // stale cached "1" behind and prove nothing.
        configCache.put(GLOBAL_ENABLED_KEY, "0");
        try {
            assertEquals(0, runner.runRound());
            assertNull(verdictOf(id));
        } finally {
            configCache.remove(GLOBAL_ENABLED_KEY);
        }
        runner.runRound();
        assertEquals("VALID", verdictOf(id));
    }

    @Test
    void expiry_wording_in_a_200_envelope_is_expired_evidence() {
        // The preset upgrade must reach rows whose stored document is still the earlier
        // wire-only preset — that is the row the operator enabled before this fix.
        long id = keepAliveRow("ka_expiry_word", base + "/ka/expiry-word");
        jdbc.update("UPDATE tp_login_state SET keepalive_expiry_rule = CAST(? AS jsonb) WHERE id = ?",
                "{\"onMatch\":\"expired\",\"rows\":[{\"type\":\"status\",\"op\":\"in\",\"expect\":[\"401\",\"403\"]}]}", id);
        forceDue(id);
        runner.runRound();
        assertEquals("EXPIRED", verdictOf(id),
                "a 200 whose body says the token expired is expiry evidence, not a healthy round");
        assertEquals(1, streakOf(id));
        assertEquals(1, statusOf(id), "one refusal is still observation, not the bound");
    }

    @Test
    void row_level_interval_override_and_backoff_cap_are_applied() throws IOException {
        long id = keepAliveRow("ka_override", base + "/ka/weird");
        // row interval 5 minutes (overrides the factory 10), streak 4 ->
        // multiplier is capped at 4x, so the next due moment is 20 minutes
        // after the last run, not 80.
        jdbc.update("UPDATE tp_login_state SET keepalive_interval_minutes = 5, keepalive_fail_streak = 4 WHERE id = ?", id);
        runner.runRound();
        assertEquals(5, streakOf(id));

        jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now() - interval '25 minutes' WHERE id = ?", id);
        runner.runRound();
        assertEquals(6, streakOf(id), "25 minutes must already be due under the 4x cap of a 5-minute row");
    }

    @Test
    void post_round_sends_the_vault_filled_template_as_json() {
        long id = keepAliveRow("ka_post", base + "/ka/shape");
        jdbc.update("UPDATE tp_login_state SET keepalive_method = 'POST',"
                + " keepalive_body_template = '{\"token\":\"{{CRED:ka_cred_ka_post}}\"}' WHERE id = ?", id);
        int before = SHAPE_HITS.get();
        runner.runRound();
        assertEquals(before + 1, SHAPE_HITS.get(), "one POST round hits the target exactly once");
        assertEquals("POST", SHAPE_METHOD.get());
        assertEquals("{\"token\":\"" + TOKEN_VALUE + "\"}", SHAPE_BODY.get(),
                "the placeholder is filled from the vault at send time");
        assertEquals("application/json", SHAPE_CONTENT_TYPE.get(),
                "a body-carrying round defaults to JSON");
        assertEquals("VALID", verdictOf(id));
        assertEquals(1, enabledOf(id));
    }

    @Test
    void get_round_drops_a_stored_template_and_sends_no_body() {
        long id = keepAliveRow("ka_get_body", base + "/ka/shape");
        jdbc.update("UPDATE tp_login_state SET keepalive_body_template = '{\"a\":1}' WHERE id = ?", id);
        runner.runRound();
        assertEquals("GET", SHAPE_METHOD.get());
        assertEquals("", SHAPE_BODY.get(), "a GET round never carries a body");
        assertEquals("VALID", verdictOf(id));
    }

    @Test
    void unsupported_verb_parks_the_row_naming_the_value_and_the_entry() {
        long id = keepAliveRow("ka_bad_verb", base + "/ka/shape");
        jdbc.update("UPDATE tp_login_state SET keepalive_method = 'DELETE' WHERE id = ?", id);
        int before = SHAPE_HITS.get();
        runner.runRound();
        assertEquals(before, SHAPE_HITS.get(), "an unsupported verb sends nothing");
        assertEquals(0, enabledOf(id));
        String reason = stopReasonOf(id);
        assertTrue(reason.contains("DELETE"), reason);
        assertTrue(reason.contains("登录态账本"), reason);
        assertEquals(1, statusOf(id), "a configuration problem is not rejection evidence");
    }

    @Test
    void unresolvable_template_reference_parks_the_row_naming_the_key() {
        long id = keepAliveRow("ka_bad_ref", base + "/ka/shape");
        jdbc.update("UPDATE tp_login_state SET keepalive_method = 'POST',"
                + " keepalive_body_template = '{\"t\":\"{{CRED:missing_ref_key}}\"}' WHERE id = ?", id);
        int before = SHAPE_HITS.get();
        runner.runRound();
        assertEquals(before, SHAPE_HITS.get(), "an unassemblable body never leaves the platform");
        assertEquals(0, enabledOf(id));
        String reason = stopReasonOf(id);
        assertTrue(reason.contains("missing_ref_key"), reason);
        assertTrue(reason.contains("凭据保险箱"), reason);
    }

    @Test
    void non_idempotent_row_waits_the_hot_interval_floor() {
        long id = keepAliveRow("ka_post_floor", base + "/ka/shape");
        jdbc.update("UPDATE tp_login_state SET keepalive_method = 'POST',"
                + " keepalive_interval_minutes = 5, last_keepalive_at = now() - interval '10 minutes'"
                + " WHERE id = ?", id);
        int before = SHAPE_HITS.get();
        runner.runRound();
        assertEquals(before, SHAPE_HITS.get(),
                "a POST row waits the non-idempotent floor even when its own interval is 5 minutes");

        jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now() - interval '31 minutes' WHERE id = ?", id);
        runner.runRound();
        assertEquals(before + 1, SHAPE_HITS.get(), "past the floor the row is due again");
    }
}
