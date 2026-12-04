package com.sixbean.testpike.core.events.domain.service.impl;

import com.sixbean.testpike.common.mq.AiDocExtractMessage;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.common.mq.ExploreRunMessage;
import com.sixbean.testpike.common.mq.JudgeSampleMessage;
import com.sixbean.testpike.common.mq.MockGenMessage;
import com.sixbean.testpike.core.common.domain.component.AfterCommitExecutor;
import com.sixbean.testpike.core.events.domain.component.RabbitEventConfig;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;


@Component
public class RabbitAiGenPublisher implements AiGenPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitAiGenPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final AfterCommitExecutor afterCommitExecutor;

    public RabbitAiGenPublisher(RabbitTemplate rabbitTemplate,
                                AfterCommitExecutor afterCommitExecutor) {
        this.rabbitTemplate = rabbitTemplate;
        this.afterCommitExecutor = afterCommitExecutor;
    }

    @Override
    public void publish(AiGenMessage message) {
        publish(message, false);
    }

    @Override
    public void publish(AiGenMessage message, boolean windowFeed) {
        String routingKey = windowFeed
                ? (message.taskType() == 2 ? ROUTING_SCRIPT_GENERATE_WINDOW : ROUTING_CASE_GENERATE_WINDOW)
                : (message.taskType() == 2 ? ROUTING_SCRIPT_GENERATE : ROUTING_CASE_GENERATE);
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, routingKey, message);
        log.info("AI generation task queued taskId={} projectId={} taskType={} routingKey={}",
                message.taskId(), message.projectId(), message.taskType(), routingKey);
    }

    @Override
    public void publishExtract(AiDocExtractMessage message) {
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_DOC_EXTRACT, message);
        log.info("document extraction task queued documentId={} projectId={} routingKey={}",
                message.documentId(), message.projectId(), ROUTING_DOC_EXTRACT);
    }

    @Override
    public void publishImageParse(com.sixbean.testpike.common.mq.AiDocImageParseMessage message) {
        // Async image transcription dispatch: one message per image
        // upload, sent after the upload transaction commits (the caller
        // registers the after-commit hook). The generation token rides inside
        // the payload so the write-back door can reject superseded runs.
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_DOC_IMAGE_PARSE, message);
        log.info("Image transcription task enqueued documentId={} projectId={} routingKey={}",
                message.documentId(), message.projectId(), ROUTING_DOC_IMAGE_PARSE);
    }

    @Override
    public void publishExploreRun(ExploreRunMessage message) {
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_EXPLORE_RUN, message);
        log.info("exploration task queued sessionId={} projectId={} routingKey={}",
                message.sessionId(), message.projectId(), ROUTING_EXPLORE_RUN);
    }

    @Override
    public void publishSpecExtract(com.sixbean.testpike.common.mq.AiSpecExtractMessage message) {
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_SPEC_EXTRACT, message);
        log.info("secondary-channel extraction task queued documentId={} projectId={} routingKey={}",
                message.documentId(), message.projectId(), ROUTING_SPEC_EXTRACT);
    }

    @Override
    public void publishJudgeSample(JudgeSampleMessage message) {
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_JUDGE_SAMPLE, message);
        log.info("LLM judge task queued runId={} sampleId={} routingKey={}",
                message.runId(), message.sampleId(), ROUTING_JUDGE_SAMPLE);
    }

    @Override
    public void publishMockGen(MockGenMessage message) {
        // Plain direct send (no afterCommit): the caller is the controller
        // publish point running outside the job-insert transaction, mirroring
        // publishSpecExtract exactly. A publish failure propagates as-is — the
        // job row is already committed and the DLQ/reconcile story is 's.
        rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_MOCK_GEN, message);
        log.info("AI mock draft job enqueued jobId={} spaceId={} routingKey={}",
                message.jobId(), message.spaceId(), ROUTING_MOCK_GEN);
    }

    @Override
    public void publishKbIngest(AiKbIngestMessage message) {
        afterCommitExecutor.execute(() -> {
            try {
                rabbitTemplate.convertAndSend(RabbitEventConfig.EXCHANGE, ROUTING_KB_INGEST, message);
                log.info("knowledge-base ingestion task queued documentId={} projectId={} routingKey={}",
                        message.documentId(), message.projectId(), ROUTING_KB_INGEST);
            } catch (RuntimeException e) {
                log.error("knowledge-base ingestion task publish failed documentId={} projectId={} (recorded, covered by reconciliation sweep)",
                        message.documentId(), message.projectId(), e);
            }
        });
    }
}
