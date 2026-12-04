package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

/**
 * Defers the knowledge-index pre-registration of a document's chunk rows
 * past the upload transaction, so the ingest consumer never reads a chunk
 * set from a rolled-back upload. Same ride shape as the image-parse dispatch
 * (one transactional seam per message family, R40). A send failure after
 * commit degrades to the extraction-time publish that already exists: the
 * pre-registration opens the semantic matching door earlier, it never
 * becomes the only producer.
 */
public class DocumentKbIngestDispatchSync implements TransactionSynchronization {

    private static final Logger log =
            LoggerFactory.getLogger(DocumentKbIngestDispatchSync.class);

    private final AiGenPublisher publisher;
    private final AiKbIngestMessage message;

    public DocumentKbIngestDispatchSync(AiGenPublisher publisher,
                                        AiKbIngestMessage message) {
        this.publisher = publisher;
        this.message = message;
    }

    @Override
    public void afterCommit() {
        try {
            publisher.publishKbIngest(message);
        } catch (RuntimeException sendFailure) {
            log.warn("Knowledge pre-registration dispatch failed after commit, "
                    + "documentId={} falls back to the extraction-time publish: {}",
                    message.documentId(), sendFailure.toString());
        }
    }
}
