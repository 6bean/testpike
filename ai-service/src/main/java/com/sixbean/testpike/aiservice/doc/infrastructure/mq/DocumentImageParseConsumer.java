package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.idempotent.ConsumeOutcome;
import com.sixbean.testpike.common.idempotent.ImageParseDedupKeys;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import com.sixbean.testpike.aiservice.gen.infrastructure.mq.AiMqConsumerPoolConfig;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Consumer of the async image transcription queue. Same single-consumption
 * posture as {@link AiDocExtractConsumer} (shared lease/renewal primitives,
 * no second copy of the outcome ladder): duplicate delivery while a holder
 * is alive acks with a duplicate_drop audit; a crashed holder (lock warm,
 * heartbeat cold) requeues instead of parking the row until lease expiry;
 * an already-deleted document acks with an entity_gone_skip audit.
 * <p>Lease window: transcription runs under the
 * {@code ai.doc.image.parse-deadline-seconds} ceiling (factory 1800s), so the
 * consume lease is 2x that — the trio (lease / ack window / vhost
 * consumer_timeout) travels together per the batch-2a topology note; the
 * watchdog renews it for long vision legs.
 */
@Component
public class DocumentImageParseConsumer {

    private static final Logger log = LoggerFactory.getLogger(DocumentImageParseConsumer.class);

    /** Consume lock lease 60min = 2x the 1800s transcription deadline ceiling. */
    static final long CONSUME_LEASE_MILLIS = 60 * 60 * 1000L;

    /** Renewal cadence = lease/3 (same calibration as the extraction chain). */
    static final long CONSUME_RENEW_INTERVAL_MILLIS = CONSUME_LEASE_MILLIS / 3;

    /** In-flight marker backstop = 2x the consume lease (no separate hot key). */
    static final long INFLIGHT_SECONDS = 2 * CONSUME_LEASE_MILLIS / 1000L;

    private final AiDocImageParseIdempotentRunner idempotentRunner;
    private final MqIdempotentConsumeSupport consumeSupport;
    private final CoreGateway coreGateway;

    public DocumentImageParseConsumer(AiDocImageParseIdempotentRunner idempotentRunner,
                                      MqIdempotentConsumeSupport consumeSupport,
                                      CoreGateway coreGateway) {
        this.idempotentRunner = idempotentRunner;
        this.consumeSupport = consumeSupport;
        this.coreGateway = coreGateway;
    }

    @RabbitListener(containerFactory = AiMqConsumerPoolConfig.BULK_FACTORY,
            queues = AiDocImageParseQueueConfig.QUEUE_NAME)
    public void onMessage(AiDocImageParseMessage message) {
        log.info("Image transcription task consumed documentId={} projectId={} parseToken={}",
                message.documentId(), message.projectId(), message.parseToken());
        String dedupKey = ImageParseDedupKeys.dedupKey(message);
        String token = UUID.randomUUID().toString();
        ConsumeOutcome outcome = consumeSupport.consumeOnce(dedupKey, token,
                () -> idempotentRunner.run(message, token, INFLIGHT_SECONDS),
                CONSUME_LEASE_MILLIS, CONSUME_RENEW_INTERVAL_MILLIS);
        if (outcome == ConsumeOutcome.DUPLICATE) {
            log.info("Image transcription delivery deduped documentId={}", message.documentId());
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("documentId", message.documentId());
            before.put("parseToken", message.parseToken());
            coreGateway.writeDuplicateDrop(
                    ImageParseDedupKeys.lockKeyPrefixFor(message),
                    message.projectId(), message.operatorId(), before);
        }
        if (outcome == ConsumeOutcome.HEARTBEAT_DEAD_REQUEUE) {
            log.warn("Image transcription redelivery found the consume lock held by a "
                    + "crashed holder -> requeue documentId={} parseToken={}",
                    message.documentId(), message.parseToken());
            throw new ImmediateRequeueAmqpException(
                    "ai.doc.image-parse redelivery found the consume lock held by a crashed holder");
        }
        if (outcome == ConsumeOutcome.ENTITY_GONE_SKIPPED) {
            log.info("Image transcription target document already deleted, skipped "
                    + "documentId={}", message.documentId());
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("documentId", message.documentId());
            before.put("parseToken", message.parseToken());
            coreGateway.writeEntityGoneSkip(
                    ImageParseDedupKeys.lockKeyPrefixFor(message),
                    message.projectId(), message.operatorId(), before);
        }
    }
}
