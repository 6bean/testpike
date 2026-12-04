package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

/**
 * Defers the image-transcription MQ dispatch past the upload transaction.
 * Two reasons the send must not run inside the transaction: a rolled-back
 * upload would otherwise strand a message pointing at a row that never
 * existed, and a broker outage would fail a request whose only remaining
 * work was queueing. After commit, a send failure degrades to a row left at
 * status 0 with a WARN — the stall sweeper's image-parsing branch owns the
 * re-dispatch path, so the message is never silently lost.
 */
public class DocumentImageParseDispatchSync implements TransactionSynchronization {

    private static final Logger log = LoggerFactory.getLogger(DocumentImageParseDispatchSync.class);

    private final AiGenPublisher publisher;
    private final AiDocImageParseMessage message;

    public DocumentImageParseDispatchSync(AiGenPublisher publisher,
                                          AiDocImageParseMessage message) {
        this.publisher = publisher;
        this.message = message;
    }

    @Override
    public void afterCommit() {
        try {
            publisher.publishImageParse(message);
        } catch (RuntimeException sendFailure) {
            log.warn("Image transcription dispatch failed after commit, documentId={} "
                    + "stays at status 0 for the stall sweeper: {}",
                    message.documentId(), sendFailure.toString());
        }
    }
}
