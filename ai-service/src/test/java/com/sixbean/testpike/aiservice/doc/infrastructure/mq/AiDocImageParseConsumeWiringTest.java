package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.service.DocumentImageTranscriber;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.testsupport.HostRedisSession;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.IdempotentAspect;
import com.sixbean.testpike.common.idempotent.ImageParseDedupKeys;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.lock.RedisReentrantLock;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Outcome-ladder wiring of the image-parse consumer (L2 with the real host
 * Redis — lock/heartbeat/idempotent keys planted and cleaned per run, never
 * mocked; the CoreGateway mock isolates the audit/write-back HTTP boundary
 * only, same posture as AiDocExtractConsumeRequeueWiringTest).
 * <p>Pinned branches: crashed holder requeues (no duplicate_drop, no
 * transcription), live holder stays a plain duplicate (ack + duplicate_drop
 * audit under the image-parse key prefix), an orphan in-flight stamp is
 * taken over and transcribes exactly once with the generation-carrying
 * write-back, a superseded-door refusal is a silent no-op, and a transcriber
 * fault still escapes for the retry / dead-letter ladder.
 */
class AiDocImageParseConsumeWiringTest {

    private static HostRedisSession session;
    private static StringRedisTemplate redis;
    private static final long DOC_BASE = 930_000_000L + (System.nanoTime() % 40_000_000L);

    @BeforeAll
    static void connect() {
        session = HostRedisSession.connect();
        redis = session.template();
    }

    @AfterAll
    static void disconnect() {
        if (session != null) {
            session.close();
        }
    }

    /** Counting fake transcriber — the two-level legs are covered by their own L2. */
    private static final class CountingTranscriber implements DocumentImageTranscriber {
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public ImageTranscribeOutcome transcribe(long documentId, long projectId,
                                                 String parseToken) {
            calls.incrementAndGet();
            return ImageTranscribeOutcome.ok("# 转录正文", "vision-transcribe");
        }

        @Override
        public ImageTranscribeOutcome transcribeAsset(long imageAssetId, long projectId,
                                                      String parseToken) {
            throw new IllegalStateException("the document-branch wiring must never take "
                    + "the asset leg: assetId=" + imageAssetId);
        }
    }

    private DocumentImageParseConsumer harness(DocumentImageTranscriber transcriber,
                                               RedisReentrantLock lock,
                                               CoreGateway gateway) {
        // the consume guard and the runner proxy share ONE aspect instance —
        // orphan takeover must clear the stamp written by that same aspect
        IdempotentAspect aspect = new IdempotentAspect(redis);
        MqIdempotentConsumeSupport support = new MqIdempotentConsumeSupport(lock, aspect);
        AspectJProxyFactory pf = new AspectJProxyFactory(
                new AiDocImageParseIdempotentRunner(transcriber, gateway,
                        org.mockito.Mockito.mock(
                                com.sixbean.testpike.aiservice.doc.domain.component.ImageTextSemanticMatcher.class)));
        pf.addAspect(aspect);
        pf.setProxyTargetClass(true);
        return new DocumentImageParseConsumer(pf.getProxy(), support, gateway);
    }

    private static void cleanup(long docId, String parseToken) {
        String dedup = ImageParseDedupKeys.dedupKey(docId, parseToken);
        String lockKey = RedisReentrantLock.LOCK_KEY_PREFIX
                + MqIdempotentConsumeSupport.CONSUME_LOCK_PREFIX + dedup;
        redis.delete(lockKey);
        redis.delete(lockKey + ":hb");
        redis.delete("idempotent:" + dedup);
    }

    @Test
    void crashedLockHolder_redeliveryNackedForRequeueNotDropped() {
        String parseToken = UUID.randomUUID().toString();
        long docId = DOC_BASE + 11;
        try {
            // forensic crash shape: lock hash alive, heartbeat absent
            redis.opsForHash().put(RedisReentrantLock.LOCK_KEY_PREFIX
                    + MqIdempotentConsumeSupport.CONSUME_LOCK_PREFIX
                    + ImageParseDedupKeys.dedupKey(docId, parseToken),
                    UUID.randomUUID().toString(), "1");
            CountingTranscriber transcriber = new CountingTranscriber();
            CoreGateway gateway = mock(CoreGateway.class);
            DocumentImageParseConsumer consumer =
                    harness(transcriber, new RedisReentrantLock(redis), gateway);

            assertThrows(ImmediateRequeueAmqpException.class,
                    () -> consumer.onMessage(new AiDocImageParseMessage(docId, 1L, 1L, parseToken)),
                    "lock held + heartbeat dead must nack back to the queue, never ack");
            assertEquals(0, transcriber.calls.get());
            verify(gateway, never()).writeDuplicateDrop(any(), anyLong(), any(), any());
        } finally {
            cleanup(docId, parseToken);
        }
    }

    @Test
    void liveLockHolder_redeliveryAcksWithDuplicateDropAudit() {
        String parseToken = UUID.randomUUID().toString();
        long docId = DOC_BASE + 12;
        try {
            String lockKey = RedisReentrantLock.LOCK_KEY_PREFIX
                    + MqIdempotentConsumeSupport.CONSUME_LOCK_PREFIX
                    + ImageParseDedupKeys.dedupKey(docId, parseToken);
            String holder = UUID.randomUUID().toString();
            redis.opsForHash().put(lockKey, holder, "1");
            redis.opsForValue().set(lockKey + ":hb", holder, 60,
                    java.util.concurrent.TimeUnit.SECONDS);

            CountingTranscriber transcriber = new CountingTranscriber();
            CoreGateway gateway = mock(CoreGateway.class);
            DocumentImageParseConsumer consumer =
                    harness(transcriber, new RedisReentrantLock(redis), gateway);

            assertDoesNotThrow(() -> consumer.onMessage(
                    new AiDocImageParseMessage(docId, 1L, 1L, parseToken)));
            assertEquals(0, transcriber.calls.get(), "duplicate must never re-transcribe");
            // audit row keyed by the shared image-parse prefix (single spelling)
            verify(gateway).writeDuplicateDrop(
                    eq(ImageParseDedupKeys.lockKeyPrefix(docId)), eq(1L), eq(1L), any());
        } finally {
            cleanup(docId, parseToken);
        }
    }

    @Test
    void orphanInFlightStamp_takeoverTranscribesOnceAndWritesBackWithToken() {
        String parseToken = UUID.randomUUID().toString();
        long docId = DOC_BASE + 13;
        try {
            redis.opsForValue().set("idempotent:" + ImageParseDedupKeys.dedupKey(docId, parseToken),
                    "E:ghost-" + parseToken, 60, java.util.concurrent.TimeUnit.SECONDS);

            CountingTranscriber transcriber = new CountingTranscriber();
            CoreGateway gateway = mock(CoreGateway.class);
            DocumentImageParseConsumer consumer =
                    harness(transcriber, new RedisReentrantLock(redis), gateway);

            assertDoesNotThrow(() -> consumer.onMessage(
                    new AiDocImageParseMessage(docId, 1L, 1L, parseToken)));
            assertEquals(1, transcriber.calls.get(), "takeover transcribes exactly once");
            ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
            verify(gateway).writeImageParseResult(eq(docId), body.capture());
            assertEquals(parseToken, body.getValue().get("parseToken"),
                    "write-back must carry the generation token the door validates");
            assertEquals(Boolean.TRUE, body.getValue().get("success"));
            assertEquals("vision-transcribe", body.getValue().get("sourceType"),
                    "the write-back body must carry the winning transcribe leg");
            String settled = redis.opsForValue()
                    .get("idempotent:" + ImageParseDedupKeys.dedupKey(docId, parseToken));
            assertTrue(settled != null && settled.startsWith("D:"),
                    "takeover settles the replay anchor, was " + settled);
        } finally {
            cleanup(docId, parseToken);
        }
    }

    @Test
    void supersededDoorRefusal_isNoOp_notRetried() {
        String parseToken = UUID.randomUUID().toString();
        long docId = DOC_BASE + 14;
        try {
            CountingTranscriber transcriber = new CountingTranscriber();
            CoreGateway gateway = mock(CoreGateway.class);
            doThrow(new ServiceException("回执代次已过期", BizErrorCode.RESOURCE_CONFLICT))
                    .when(gateway).writeImageParseResult(eq(docId), any());
            DocumentImageParseConsumer consumer =
                    harness(transcriber, new RedisReentrantLock(redis), gateway);

            assertDoesNotThrow(() -> consumer.onMessage(
                    new AiDocImageParseMessage(docId, 1L, 1L, parseToken)),
                    "a newer generation owns the row — the stale write-back acks quietly");
            verify(gateway, never()).writeDuplicateDrop(any(), anyLong(), any(), any());
        } finally {
            cleanup(docId, parseToken);
        }
    }

    @Test
    void transcriberFault_escapesForRetryLadder() {
        String parseToken = UUID.randomUUID().toString();
        long docId = DOC_BASE + 15;
        try {
            DocumentImageTranscriber broken = new DocumentImageTranscriber() {
                @Override
                public ImageTranscribeOutcome transcribe(long documentId, long projectId,
                                                         String tokenIn) {
                    throw new IllegalStateException("storage unreachable");
                }

                @Override
                public ImageTranscribeOutcome transcribeAsset(long imageAssetId, long projectId,
                                                              String tokenIn) {
                    throw new IllegalStateException("storage unreachable");
                }
            };
            CoreGateway gateway = mock(CoreGateway.class);
            DocumentImageParseConsumer consumer =
                    harness(broken, new RedisReentrantLock(redis), gateway);

            assertThrows(IllegalStateException.class, () -> consumer.onMessage(
                    new AiDocImageParseMessage(docId, 1L, 1L, parseToken)),
                    "infrastructure faults must reach the container retry ladder intact");
            verify(gateway, never()).writeImageParseResult(anyLong(), any());
        } finally {
            cleanup(docId, parseToken);
        }
    }
}
