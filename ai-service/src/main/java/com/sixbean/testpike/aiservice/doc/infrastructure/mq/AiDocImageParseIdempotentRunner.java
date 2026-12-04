package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.doc.api.dto.ImageTranscribeOutcome;
import com.sixbean.testpike.aiservice.doc.domain.service.DocumentImageTranscriber;
import com.sixbean.testpike.aiservice.doc.domain.component.ImageTextSemanticMatcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.idempotent.Idempotent;
import com.sixbean.testpike.common.idempotent.ImageParseDedupKeys;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single-execution seam of one image transcription generation. The
 * {@code @Idempotent} key reuses {@link ImageParseDedupKeys} through a SpEL
 * static call so the annotation and the consumer's consume lock evaluate the
 * exact same grammar (one spelling of the layout, R40).
 * <p>Body shape: run the two-level transcriber, then hand the outcome to the
 * generation-guarded parse-result door. An honest refusal outcome (both legs
 * failed) is still a SUCCESSFUL consumption — the row lands at the failed
 * status with the named reasons; only infrastructure faults escape as
 * exceptions so the container retry / dead-letter ladder applies to them.
 * A door refusal on a superseded generation (RESOURCE_CONFLICT) is an
 * expected no-op: the newer run owns the row now.
 */
@Component
public class AiDocImageParseIdempotentRunner {

    private static final Logger log = LoggerFactory.getLogger(AiDocImageParseIdempotentRunner.class);

    private final DocumentImageTranscriber transcriber;
    private final CoreGateway coreGateway;
    private final ImageTextSemanticMatcher semanticMatcher;

    public AiDocImageParseIdempotentRunner(DocumentImageTranscriber transcriber,
                                           CoreGateway coreGateway,
                                           ImageTextSemanticMatcher semanticMatcher) {
        this.transcriber = transcriber;
        this.coreGateway = coreGateway;
        this.semanticMatcher = semanticMatcher;
    }

    @Idempotent(key = "T(com.sixbean.testpike.common.idempotent.ImageParseDedupKeys)"
            + ".dedupKey(#message)",
            inflightTtl = "#inflightSeconds")
    public String run(AiDocImageParseMessage message, String token, long inflightSeconds) {
        if (message.imageAssetId() > 0) {
            return runAsset(message, token);
        }
        ImageTranscribeOutcome outcome = transcriber.transcribe(
                message.documentId(), message.projectId(), message.parseToken());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("parseToken", message.parseToken());
        body.put("success", outcome.success());
        body.put("markdown", outcome.markdown());
        body.put("errorMsg", outcome.errorMsg());
        // Provenance travels with the receipt: the booking door records the
        // winning leg on tp_document.transcribe_route (null = no provenance).
        body.put("sourceType", outcome.sourceType());
        try {
            coreGateway.writeImageParseResult(message.documentId(), body);
        } catch (ServiceException superseded) {
            if (superseded.getCode() != null
                    && superseded.getCode() == BizErrorCode.RESOURCE_CONFLICT) {
                log.info("Image transcription write-back refused (row already terminal "
                        + "or superseded generation) documentId={}", message.documentId());
                return token;
            }
            throw superseded;
        }
        log.info("Image transcription write-back landed documentId={} success={}",
                message.documentId(), outcome.success());
        return token;
    }

    /**
     * Embedded-picture branch: run the semantic summary leg, then book the
     * receipt on the asset door. Same conflict posture as the document
     * branch — a row already booked (done is terminal) makes this receipt a
     * no-op, so a duplicate delivery never overwrites a summary the matching
     * stage already consumed.
     */
    private String runAsset(AiDocImageParseMessage message, String token) {
        ImageTranscribeOutcome outcome = transcriber.transcribeAsset(
                message.imageAssetId(), message.projectId(), message.parseToken());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("parseToken", message.parseToken());
        body.put("success", outcome.success());
        body.put("summary", outcome.markdown());
        body.put("summaryJson", outcome.summaryJson());
        body.put("ocrText", outcome.ocrText());
        body.put("ocrEngine", outcome.ocrEngine());
        body.put("ocrStatus", outcome.ocrStatus());
        body.put("ocrError", outcome.ocrError());
        body.put("errorMsg", outcome.errorMsg());
        body.put("sourceType", outcome.sourceType());
        try {
            coreGateway.writeImageAssetParseResult(message.imageAssetId(), body);
        } catch (ServiceException superseded) {
            if (superseded.getCode() != null
                    && superseded.getCode() == BizErrorCode.RESOURCE_CONFLICT) {
                log.info("Asset summary write-back refused (row already booked) assetId={}",
                        message.imageAssetId());
                return token;
            }
            throw superseded;
        }
        log.info("Asset summary write-back landed assetId={} success={}",
                message.imageAssetId(), outcome.success());
        // Semantic matching stage of the picture-text channels: once the
        // summary is booked, rank chapter candidates for it and hand them
        // to the confirmation queue. Fail-soft on purpose — a retrieval or
        // booking fault must never invalidate the transcription receipt;
        // the core-side idempotent scanner re-sweeps pictures still pending
        // (that ledger path is the retry, so nothing is lost here).
        if (outcome.success()) {
            try {
                semanticMatcher.matchAndBook(message.documentId(), message.projectId(),
                        message.imageAssetId(), outcome.markdown());
            } catch (RuntimeException e) {
                log.warn("Semantic matching stage failed; the picture stays pending for "
                        + "the ledger scanner assetId={} reason={}",
                        message.imageAssetId(), String.valueOf(e.getMessage()));
            }
        }
        return token;
    }
}
