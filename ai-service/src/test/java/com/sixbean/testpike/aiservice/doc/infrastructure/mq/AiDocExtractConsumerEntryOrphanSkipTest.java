package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.doc.domain.service.DocExtractService;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.idempotent.IdempotentAspect;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.lock.RedisReentrantLock;
import com.sixbean.testpike.common.mq.AiDocExtractMessage;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Entry-level orphan-document fail-fast (log-noise defect family: a delivery
 * for an already-deleted document used to run the whole heavy extraction
 * pipeline — bucket-reuse recalc over hundreds of rows included — and only
 * then surface the entity-gone signal, holding the delivery un-acked past
 * the broker consumer_timeout and forcing a 406 channel close + redelivery.
 * <p>The consumer must instead PROVE the document is gone at the entry seam
 * (core GET /internal/documents/{id} via the existing gateway method, no
 * second existence door) and ack + write the same skip audit before any
 * execution call. A probe outage is NOT proof: the delivery then falls
 * through to the legacy path so core downtime can never silently drop work.
 * <p>Harness posture identical to {@link AiDocExtractEntityGoneSkipTest}:
 * local Redis 6379 (real lock/idempotency layer) + local HTTP stub standing
 * in for the core doors (environment-level stand-in, not a business mock).
 */
class AiDocExtractConsumerEntryOrphanSkipTest {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;
    private static HttpServer coreStub;
    private static volatile String documentMode = "present";
    private static volatile String lastAuditBody;
    private static volatile String lastAuditPath;
    private static final long DOC_BASE = 940_000_000L + (System.nanoTime() % 30_000_000L);

    @BeforeAll
    static void setUp() throws IOException {
        factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
        coreStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        coreStub.createContext("/", AiDocExtractConsumerEntryOrphanSkipTest::handleCore);
        coreStub.start();
    }

    @AfterAll
    static void tearDown() {
        if (coreStub != null) {
            coreStub.stop(0);
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    /** One stub covers both doors the consumer touches: the document read and the audit write. */
    private static void handleCore(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        if (path.startsWith("/internal/documents/")) {
            String body = switch (documentMode) {
                case "gone" -> "{\"code\":\"" + BizErrorCode.NOT_FOUND
                        + "\",\"msg\":\"document not found\",\"data\":null}";
                case "outage" -> "gateway went away";
                default -> "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"id\":1,\"name\":\"stub\"}}";
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            int status = "outage".equals(documentMode) ? 500 : 200;
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
            return;
        }
        if (path.startsWith("/internal/audit-logs")) {
            lastAuditPath = path;
            lastAuditBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        } else {
            // other core doors the consumer reads (sys-config TTL probe) answer ok
            // without touching the audit recorder — only the audit door is pinned here
            exchange.getRequestBody().readAllBytes();
        }
        byte[] ok = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, ok.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(ok);
        }
    }

    private AiDocExtractConsumer harness(ExtractCallCounter service) {
        MqIdempotentConsumeSupport support =
                new MqIdempotentConsumeSupport(new RedisReentrantLock(redis));
        AspectJProxyFactory pf = new AspectJProxyFactory(
                new AiDocExtractIdempotentRunner(service));
        pf.addAspect(new IdempotentAspect(redis));
        pf.setProxyTargetClass(true);
        String base = "http://127.0.0.1:" + coreStub.getAddress().getPort();
        return new AiDocExtractConsumer(pf.getProxy(), support, new CoreGateway(base));
    }

    private AiDocExtractMessage message(long documentId) {
        return new AiDocExtractMessage(documentId, 1L, 1L, null, UUID.randomUUID().toString());
    }

    @Test
    void provenGoneDocument_isAckedAndAuditedBeforeAnyExecution() {
        documentMode = "gone";
        lastAuditBody = null;
        lastAuditPath = null;
        ExtractCallCounter service = new ExtractCallCounter();
        long docId = DOC_BASE + 31;

        harness(service).onMessage(message(docId));

        assertEquals(0, service.calls.get(),
                "entry probe must short-circuit BEFORE the heavy extraction body runs");
        assertNotNull(lastAuditBody, "entry skip must leave an audit — silent drop is forbidden");
        assertTrue(lastAuditPath.endsWith("/internal/audit-logs"),
                "skip audit rides the same hash-chain door as the in-body entity-gone skip");
        assertTrue(lastAuditBody.contains("MQ_ENTITY_GONE_SKIP"),
                "same action marker as the in-body path: " + lastAuditBody);
        assertTrue(lastAuditBody.contains("ai-doc-extract:" + docId),
                "objectId mirrors the duplicate_drop line: " + lastAuditBody);
    }

    @Test
    void probeOutage_fallsThroughToLegacyPath() {
        documentMode = "outage";
        lastAuditBody = null;
        ExtractCallCounter service = new ExtractCallCounter();

        harness(service).onMessage(message(DOC_BASE + 32));

        assertEquals(1, service.calls.get(),
                "a probe outage is not proof of deletion — the legacy path must still run");
        assertNull(lastAuditBody, "no skip audit may be written for a fall-through delivery");
    }

    @Test
    void presentDocument_runsNormallyWithoutSkipAudit() {
        documentMode = "present";
        lastAuditBody = null;
        ExtractCallCounter service = new ExtractCallCounter();

        harness(service).onMessage(message(DOC_BASE + 33));

        assertEquals(1, service.calls.get(), "live document keeps today's execution path");
        assertNull(lastAuditBody, "normal runs write no entity-gone audit");
    }
}
