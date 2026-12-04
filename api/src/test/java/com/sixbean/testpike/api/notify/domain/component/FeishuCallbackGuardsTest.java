package com.sixbean.testpike.api.notify.domain.component;

import com.sixbean.testpike.api.ApiApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(classes = ApiApplication.class)
class FeishuCallbackGuardsTest {

    @Autowired
    private StringRedisTemplate redis;

    private final String fingerprint = UUID.randomUUID().toString();

    @AfterEach
    void clean() {
        redis.delete(NonceReplayGuard.KEY_PREFIX + "n-" + fingerprint);
        redis.delete(CallbackRateLimiter.KEY_PREFIX + "ip-" + fingerprint);
    }

    @Test
    void nonceFirstSeenPasses_secondReplayDenied_ttlCoversTimestampWindow() {
        NonceReplayGuard guard = new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS);
        String nonce = "n-" + fingerprint;
        assertTrue(guard.firstSeen(nonce), "the first arrival must pass");
        assertFalse(guard.firstSeen(nonce), "the same nonce arriving twice is a replay and must be denied");
        Long ttl = redis.getExpire(NonceReplayGuard.KEY_PREFIX + nonce);
        assertTrue(ttl != null && ttl > 0 && ttl <= 600,
                "nonce TTL must cover the +/- 5min timestamp window (within 600s), measured " + ttl);
    }

    @Test
    void emptyNonceIsDenied() {
        assertFalse(new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS).firstSeen(null));
        assertFalse(new NonceReplayGuard(redis, () -> NonceReplayGuard.DEFAULT_TTL_SECONDS).firstSeen(""));
    }

    @Test
    void rateLimitPassesWithinWindow_denialCarriesRetryGuidance() {
        CallbackRateLimiter limiter = new CallbackRateLimiter(redis, () -> 3, () -> CallbackRateLimiter.DEFAULT_WINDOW_SECONDS);
        String ip = "ip-" + fingerprint;
        for (int i = 1; i <= 3; i++) {
            assertTrue(limiter.tryAcquire(ip).allowed(), "call " + i + " must pass");
        }
        CallbackDecision blocked = limiter.tryAcquire(ip);
        assertFalse(blocked.allowed(), "call 4 must be denied");
        assertTrue(blocked.message().contains("seconds"), "the message must carry retry guidance: " + blocked.message());
        assertEquals("4", redis.opsForValue().get(CallbackRateLimiter.KEY_PREFIX + ip));
    }

    @Test
    void limitIsHotReadFromSupplierEveryCall() {
        String ip = "ip-" + fingerprint + "-hot";
        java.util.concurrent.atomic.AtomicInteger limit = new java.util.concurrent.atomic.AtomicInteger(2);
        CallbackRateLimiter limiter = new CallbackRateLimiter(redis, limit::get, () -> CallbackRateLimiter.DEFAULT_WINDOW_SECONDS);
        assertTrue(limiter.tryAcquire(ip).allowed());
        assertTrue(limiter.tryAcquire(ip).allowed());
        assertFalse(limiter.tryAcquire(ip).allowed());
        limit.set(5);
        assertTrue(limiter.tryAcquire(ip).allowed(), "raising the limit must restore passage in the same window (hot read)");
        redis.delete(CallbackRateLimiter.KEY_PREFIX + ip);
    }
}
