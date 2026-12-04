package com.sixbean.testpike.core.help.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read-side trigger of the help language completion channel: when a user opens
 * a domain in a language whose corpus is incomplete (but the authoritative
 * Chinese corpus exists), core asks ai-service to translate the missing
 * chapters, persists them through the idempotent upsert door and serves the
 * completed rows in the same call. A fallback to the Chinese text is forbidden
 * by design: the read either completes the language or honestly returns only
 * the rows that exist for it.
 *
 * <p>The ai-service side here is a local loopback HTTP stub standing in for
 * the external service process (no bean-level mocking of the request chain);
 * the client, envelope parsing, persistence and ledger frames all run for real.
 */
@SpringBootTest(classes = com.sixbean.testpike.core.CoreApplication.class)
class HelpCompletionTriggerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicInteger TRANSLATE_CALLS = new AtomicInteger();
    /** true: the stub answers with a contract-valid envelope; false: 500 to force the failure branch. */
    private static volatile boolean stubSucceeds = true;
    private static final HttpServer STUB = startStub();

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/internal/help-intl/translate", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                TRANSLATE_CALLS.incrementAndGet();
                byte[] reply;
                int status;
                if (stubSucceeds) {
                    Map<String, Object> request = JSON.readValue(body, Map.class);
                    List<Map<String, Object>> chapters = cast(request.get("chapters"));
                    List<Map<String, Object>> translated = new ArrayList<>();
                    for (Map<String, Object> chapter : chapters) {
                        translated.add(Map.of(
                                "sortNo", chapter.get("sortNo"),
                                "title", "EN chapter " + chapter.get("sortNo"),
                                "bodyMd", "Translated english body " + chapter.get("sortNo")));
                    }
                    reply = JSON.writeValueAsBytes(Map.of("code", "0", "msg", "", "data", Map.of(
                            "domainCode", request.get("domainCode"),
                            "targetLang", request.get("targetLang"),
                            "chapters", translated,
                            "model", "stub-model")));
                    status = 200;
                } else {
                    reply = "{\"code\":\"500\",\"msg\":\"stub failure\"}".getBytes(StandardCharsets.UTF_8);
                    status = 500;
                }
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, reply.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(reply);
                }
            });
            server.start();
            return server;
        } catch (IOException unavailable) {
            throw new IllegalStateException("loopback ai-service stub cannot start", unavailable);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> cast(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @DynamicPropertySource
    static void aiServiceEndpoint(DynamicPropertyRegistry registry) {
        registry.add("aiservice.base-url", () -> "http://127.0.0.1:" + STUB.getAddress().getPort());
    }

    @Autowired
    private HelpService helpService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        TRANSLATE_CALLS.set(0);
        stubSucceeds = true;
        jdbcTemplate.update("DELETE FROM tp_help_doc WHERE domain_code LIKE 'TEST%'");
        jdbcTemplate.update("DELETE FROM tp_ai_task_event WHERE job_ref LIKE 'TEST%'");
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = '1' WHERE config_key = 'ai.help.intl-completion'");
    }

    @AfterEach
    void restoreSwitch() {
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = '1' WHERE config_key = 'ai.help.intl-completion'");
    }

    private void seedZh(String domain, int sort, String title, String body) {
        jdbcTemplate.update(
                "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, lang, translation_source)"
                        + " VALUES (?, ?, ?, ?, 'zh', 'human')",
                domain, title, body, sort);
    }

    @Test
    void uncoveredLanguageTriggersTranslationAndServesCompletedRows() {
        seedZh("TESTTRIG", 1, "第一章", "中文正文一"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)
        seedZh("TESTTRIG", 2, "第二章", "中文正文二"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)

        List<HelpDocInfo> en = helpService.detail("TESTTRIG", "en");

        assertEquals(1, TRANSLATE_CALLS.get(), "one translate call for the uncovered gap");
        assertEquals(2, en.size(), "the same request serves the completed english corpus");
        assertEquals("EN chapter 1", en.get(0).title());
        assertEquals("en", en.get(0).lang(), "no fallback to the chinese text is allowed");
        Integer aiRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_help_doc WHERE domain_code = 'TESTTRIG' AND lang = 'en'"
                        + " AND translation_source = 'ai'", Integer.class);
        assertEquals(2, aiRows, "completed rows carry the auditable ai origin tag");
        Integer frames = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_ai_task_event WHERE job_kind = 'help-complete'"
                        + " AND job_ref = 'TESTTRIG:en'", Integer.class);
        assertTrue(frames != null && frames >= 2, "start and done process frames land for the tail window");
    }

    @Test
    void coveredLanguageReusesStoredRowsWithZeroCalls() {
        seedZh("TESTHIT", 1, "第一章", "中文正文一"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)
        helpService.persistGeneratedChapters("TESTHIT", "en",
                List.of(new HelpDocInfo(0L, "TESTHIT", "Chapter one", "english body", 1, null, null, "en")),
                "ai", null);

        List<HelpDocInfo> en = helpService.detail("TESTHIT", "en");

        assertEquals(1, en.size());
        assertEquals(0, TRANSLATE_CALLS.get(), "a covered language must reuse the stored corpus (zero re-translation)");
    }

    @Test
    void closedSwitchSkipsTheRemoteCall() {
        seedZh("TESTOFF", 1, "第一章", "中文正文一"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = '0' WHERE config_key = 'ai.help.intl-completion'");

        List<HelpDocInfo> en = helpService.detail("TESTOFF", "en");

        assertTrue(en.isEmpty(), "with completion closed the read serves only stored rows of the target language");
        assertEquals(0, TRANSLATE_CALLS.get(), "a closed switch must not reach ai-service");
    }

    @Test
    void chineseReadNeverTriggersCompletion() {
        seedZh("TESTZH", 1, "第一章", "中文正文一"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)

        List<HelpDocInfo> zh = helpService.detail("TESTZH", "zh");

        assertEquals(1, zh.size());
        assertEquals(0, TRANSLATE_CALLS.get(), "the authoritative language needs no completion hop");
    }

    @Test
    void aiServiceFailureKeepsTheReadAlive() {
        seedZh("TESTFAIL", 1, "第一章", "中文正文一"); // no-cjk-keep: the chinese corpus fixture is itself the translation subject (business content data)
        stubSucceeds = false;

        List<HelpDocInfo> en = assertDoesNotThrow(() -> helpService.detail("TESTFAIL", "en"),
                "completion is additive convenience: a failed generation must never fail the help read");
        assertTrue(en.isEmpty(), "the honest empty target-language result is served instead of another language");
        Integer errorFrames = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_ai_task_event WHERE job_kind = 'help-complete'"
                        + " AND job_ref = 'TESTFAIL:en' AND level = 'error'", Integer.class);
        assertTrue(errorFrames != null && errorFrames >= 1, "the failed hop leaves an error frame for the tail window");
    }
}
