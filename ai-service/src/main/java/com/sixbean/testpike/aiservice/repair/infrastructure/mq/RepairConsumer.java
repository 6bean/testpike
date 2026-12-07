package com.sixbean.testpike.aiservice.repair.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.repair.domain.service.ScriptRepairLoopService;
import com.sixbean.testpike.common.idempotent.ConsumeOutcome;
import com.sixbean.testpike.common.idempotent.MqIdempotentConsumeSupport;
import com.sixbean.testpike.common.mq.ExecFailedEventMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;


@Component
public class RepairConsumer {

    private static final Logger log = LoggerFactory.getLogger(RepairConsumer.class);

    
    static final long CONSUME_LEASE_MILLIS = 30 * 60 * 1000L;

    private final RepairIdempotentRunner idempotentRunner;
    private final MqIdempotentConsumeSupport consumeSupport;
    private final CoreGateway coreGateway;

    public RepairConsumer(RepairIdempotentRunner idempotentRunner,
                          MqIdempotentConsumeSupport consumeSupport,
                          CoreGateway coreGateway) {
        this.idempotentRunner = idempotentRunner;
        this.consumeSupport = consumeSupport;
        this.coreGateway = coreGateway;
    }

    @RabbitListener(queues = RepairQueueConfig.QUEUE_NAME)
    public void onMessage(ExecFailedEventMessage message) {
        if (!isRepairable(message)) {
            return;
        }
        log.info("B4 repair loop consumed taskId={} caseId={} projectId={} errorType={}",
                message.execTaskId(), message.caseId(), message.projectId(),
                message.execErrorType());
        String dedupKey = dedupKey(message);
        String token = UUID.randomUUID().toString();
        // Bind the originating request language for the whole turn (the same
        // scope shape the classify and chat consumers use, R40): the card the
        // repair loop lands then follows the operator's language.
        ConsumeOutcome outcome;
        try (com.sixbean.testpike.common.config.LocaleThreadScope ignored =
                     com.sixbean.testpike.common.config.LocaleThreadScope.bind(message.locale())) {
            outcome = consumeSupport.consumeOnce(dedupKey, token,
                    () -> idempotentRunner.run(message, token), CONSUME_LEASE_MILLIS);
        }
        if (outcome == ConsumeOutcome.DUPLICATE) {
            log.info("B4 repair loop duplicate delivery skipped (idempotent) taskId={}", message.execTaskId());
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("execTaskId", message.execTaskId());
            before.put("caseId", message.caseId());
            coreGateway.writeDuplicateDrop(dedupKey, message.projectId(),
                    message.operatorId(), before);
        }
        // noise reduction: failed task/case already deleted -> ack + skip audit
        if (outcome == ConsumeOutcome.ENTITY_GONE_SKIPPED) {
            log.info("B4 repair loop entity deleted, skipped quietly taskId={}", message.execTaskId());
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("execTaskId", message.execTaskId());
            before.put("caseId", message.caseId());
            coreGateway.writeEntityGoneSkip(dedupKey, message.projectId(),
                    message.operatorId(), before);
        }
    }

    
    private static boolean isRepairable(ExecFailedEventMessage message) {
        return message != null && message.execTaskId() != null && message.projectId() != null;
    }

    /**
     * Dedup slot of one failure message, shared with the idempotent runner so
     * the two guards can never disagree. A resumed round carries its own action
     * marker and must ride a separate slot: keyed only by the execution task
     * id, the resume would be dropped as a duplicate of the failure that opened
     * the question card. A bare redelivery keeps the legacy key.
     */
    public static String dedupKey(ExecFailedEventMessage message) {
        String base = "exec-repair:task:" + message.execTaskId();
        String action = message.action();
        return action == null || action.isBlank() ? base : base + ":" + action;
    }
}
