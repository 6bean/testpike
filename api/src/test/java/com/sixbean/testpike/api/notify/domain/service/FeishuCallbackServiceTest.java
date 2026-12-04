package com.sixbean.testpike.api.notify.domain.service;

import com.sixbean.testpike.api.ApiApplication;
import com.sixbean.testpike.api.notify.domain.component.CallbackRateLimiter;
import com.sixbean.testpike.api.notify.domain.component.FeishuCallbackVerifier;
import com.sixbean.testpike.api.notify.domain.component.NonceReplayGuard;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;
import com.sixbean.testpike.common.notify.ReadTokenSigner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(classes = ApiApplication.class)
class FeishuCallbackServiceTest {

    private static final String KEY = "test-callback-encrypt-key-" + UUID.randomUUID();

    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private IdempotentGuard idempotentGuard;

    private StubNotificationReadClient readClient;

    private java.util.List<String> auditDenied;

    private FeishuCallbackService service;

    @BeforeEach
    void setUp() {
        readClient = new StubNotificationReadClient();
        auditDenied = new java.util.ArrayList<>();
        service = new FeishuCallbackService(
                new FeishuCallbackVerifier(() -> KEY),
                new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS),
                idempotentGuard,
                readClient,
                auditDenied::add,
                new CallbackRateLimiter(redis, () -> 100, () -> CallbackRateLimiter.DEFAULT_WINDOW_SECONDS));
    }

    private String legalBody(long notificationId, long userId, String eventId, String nonce,
                             String ts, String sigOfToken, String key) {
        String tokenPayload = notificationId + ":" + userId + ":" + ts;
        String sig = sigOfToken == null
                ? ReadTokenSigner.sign(tokenPayload, key) : sigOfToken;
        return "{\"event_id\":\"" + eventId + "\",\"action_value\":{\"payload\":\""
                + tokenPayload + "\",\"sig\":\"" + sig + "\"}}";
    }

    private String headerTs() {
        return String.valueOf(System.currentTimeMillis() / 1000);
    }

    @Test
    void legalCallbackMarksReadThroughCoreAndPasses() {
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(42L, 7L, "evt-" + nonce, nonce, ts, null, KEY);
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        service.handle(body, ts, nonce, sig, "127.0.0.1");
        assertEquals(42L, readClient.lastId, "the notification id must reach core unchanged");
        assertEquals(7L, readClient.lastUserId, "the recipient comes from the userId embedded in the signed token");
        assertTrue(auditDenied.isEmpty(), "a successful callback must not leave a denial audit entry");
    }

    @Test
    void wrongSignatureDeniedWith401AndZeroWritesWithAudit() {
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(42L, 7L, "evt-" + nonce, nonce, ts, null, KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle(body, ts, nonce, "ZmFrZS1zaWduYXR1cmU=", "127.0.0.1"));
        assertEquals(40101, ex.getCode(), "UNAUTHORIZED = 40101 (HTTP 401 mapping)");
        assertTrue(readClient.calls == 0, "verification failure means zero core writes (verify before write)");
        assertEquals(1, auditDenied.size(), "a denial must leave an audit trail");
    }

    @Test
    void timestampOutsideWindowDeniedWith401() {
        String oldTs = String.valueOf(System.currentTimeMillis() / 1000 - 400);
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(1L, 1L, "evt", nonce, oldTs, null, KEY);
        String sig = FeishuCallbackVerifier.sign(oldTs, nonce, body, KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle(body, oldTs, nonce, sig, "127.0.0.1"));
        assertEquals(40101, ex.getCode());
        assertEquals(0, readClient.calls);
    }

    @Test
    void nonceReplayFirstPassesSecondDeniedAndWritesOnce() {
        String ts = headerTs();
        String nonce = "replay-" + UUID.randomUUID();
        String body = legalBody(9L, 3L, "evt-" + nonce, nonce, ts, null, KEY);
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        service.handle(body, ts, nonce, sig, "127.0.0.1");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle(body, ts, nonce, sig, "127.0.0.1"));
        assertEquals(40101, ex.getCode(), "a replay denial uses the same unauthorized code as verification failure");
        assertEquals(1, readClient.calls, "the replayed second call must not reach core");
    }

    @Test
    void tamperedReadTokenDeniedWith403AndZeroWrites() {
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(42L, 7L, "evt-" + nonce, nonce, ts,
                ReadTokenSigner.sign("42:999:" + ts, KEY), KEY);
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle(body, ts, nonce, sig, "127.0.0.1"));
        assertEquals(40301, ex.getCode(), "a token that disagrees with the action is an authorization denial");
        assertEquals(0, readClient.calls);
        assertEquals(1, auditDenied.size());
    }

    @Test
    void duplicateCallbackForSameEventIdIsIdempotent() {
        long id = 77L;
        String userId = "5";
        String eventId = "dup-" + UUID.randomUUID();
        String ts = headerTs();
        String n1 = UUID.randomUUID().toString();
        String n2 = UUID.randomUUID().toString();
        String b1 = legalBody(id, Long.parseLong(userId), eventId, n1, ts, null, KEY);
        String b2 = legalBody(id, Long.parseLong(userId), eventId, n2, ts, null, KEY);
        service.handle(b1, ts, n1, FeishuCallbackVerifier.sign(ts, n1, b1, KEY), "127.0.0.1");
        service.handle(b2, ts, n2, FeishuCallbackVerifier.sign(ts, n2, b2, KEY), "127.0.0.1");
        assertEquals(1, readClient.calls, "a second callback with the same event_id applies the mark exactly once");
    }

    @Test
    void missingEncryptKeyDeniesEveryCallback() {
        FeishuCallbackService noKey = new FeishuCallbackService(
                new FeishuCallbackVerifier(() -> ""),
                new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS), idempotentGuard, readClient,
                m -> {
                }, new CallbackRateLimiter(redis, () -> 100, () -> CallbackRateLimiter.DEFAULT_WINDOW_SECONDS));
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(1L, 1L, "evt", nonce, ts, null, KEY);
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> noKey.handle(body, ts, nonce, sig, "127.0.0.1"));
        assertEquals(40101, ex.getCode());
        assertEquals(0, readClient.calls);
    }

    @Test
    void coreWriteFailurePropagatesWithoutSwallowing() {
        readClient.failWith = new ServiceException("notification not found or not accessible", 40401);
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String body = legalBody(404L, 7L, "evt-" + nonce, nonce, ts, null, KEY);
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle(body, ts, nonce, sig, "127.0.0.1"));
        assertEquals(40401, ex.getCode());
    }

    @Test
    void invalidJsonBodyDeniedWith400() {
        String ts = headerTs();
        String nonce = UUID.randomUUID().toString();
        String sig = FeishuCallbackVerifier.sign(ts, nonce, "not-json", KEY);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.handle("not-json", ts, nonce, sig, "127.0.0.1"));
        assertEquals(40001, ex.getCode());
        assertEquals(0, readClient.calls);
    }

    @Test
    void rateLimitExceededDeniedWithZeroWrites() {
        String ip = "lim-" + UUID.randomUUID();
        FeishuCallbackService tight = new FeishuCallbackService(
                new FeishuCallbackVerifier(() -> KEY),
                new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS), idempotentGuard, readClient,
                m -> {
                }, new CallbackRateLimiter(redis, () -> 1, () -> CallbackRateLimiter.DEFAULT_WINDOW_SECONDS));
        String ts = headerTs();
        String n1 = UUID.randomUUID().toString();
        String body = legalBody(2L, 8L, "evt-" + n1, n1, ts, null, KEY);
        String sig = FeishuCallbackVerifier.sign(ts, n1, body, KEY);
        tight.handle(body, ts, n1, sig, ip);
        String n2 = UUID.randomUUID().toString();
        String body2 = legalBody(2L, 8L, "evt-" + n2, n2, ts, null, KEY);
        ServiceException ex = assertThrows(ServiceException.class, () -> tight.handle(body2, ts, n2,
                FeishuCallbackVerifier.sign(ts, n2, body2, KEY), ip));
        assertEquals(42901, ex.getCode());
        assertEquals(1, readClient.calls, "a request over the limit must not reach core");
    }

    private static final class StubNotificationReadClient
            implements com.sixbean.testpike.api.notify.infrastructure.remote.client.NotificationReadClient {
        long lastId;
        long lastUserId;
        int calls;
        RuntimeException failWith;

        @Override
        public void markRead(long notificationId, long userId) {
            calls++;
            if (failWith != null) {
                throw failWith;
            }
            lastId = notificationId;
            lastUserId = userId;
        }
    }
}
