package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.domain.component.ImageTextSemanticMatcher;
import com.sixbean.testpike.aiservice.doc.domain.service.ImageMatchRescanService;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Semantic rescan body — see the interface javadoc for why this leg exists.
 * Every door it touches is an existing one: the candidate read door, the
 * per-document pending-target door and the matcher's own booking pass, so
 * the sweep adds a retry without adding a second matching rule (the ledger
 * door still owns the floor and the queue semantics).
 */
@Service
public class ImageMatchRescanServiceImpl implements ImageMatchRescanService {

    private static final Logger log = LoggerFactory.getLogger(ImageMatchRescanServiceImpl.class);

    /** Per-document picture cap inside one sweep; leftovers retry next tick. */
    private static final int PICTURE_BATCH = 200;

    private final CoreGateway coreGateway;
    private final ImageTextSemanticMatcher matcher;

    public ImageMatchRescanServiceImpl(CoreGateway coreGateway,
                                       ImageTextSemanticMatcher matcher) {
        this.coreGateway = coreGateway;
        this.matcher = matcher;
    }

    @Override
    public int rescanOnce(int limit) {
        List<Map<String, Object>> candidates = coreGateway.listImageMatchRescanCandidates(limit);
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        int covered = 0;
        for (Map<String, Object> row : candidates) {
            if (!(row.get("documentId") instanceof Number documentId)
                    || !(row.get("projectId") instanceof Number projectId)) {
                continue;
            }
            try {
                List<Map<String, Object>> targets =
                        coreGateway.pendingImageMatchTargets(documentId.longValue(), PICTURE_BATCH);
                List<Long> attempted = new java.util.ArrayList<>();
                if (targets != null) {
                    for (Map<String, Object> target : targets) {
                        if (target.get("imageId") instanceof Number imageId) {
                            attempted.add(imageId.longValue());
                        }
                        bookOne(documentId.longValue(), projectId.longValue(), target);
                    }
                }
                coreGateway.recordRescanAttempts(attempted);
                covered++;
            } catch (RuntimeException ex) {
                log.warn("semantic rescan failed for document {}, left for the next sweep: {}",
                        documentId, ex.getMessage());
                reportPendingRetry(documentId.longValue());
            }
        }
        return covered;
    }

    /**
     * The failed-document counter must never itself abort the sweep: if the
     * retry report is unreachable the document simply stays pending work,
     * which is exactly what the next tick re-reads.
     */
    private void reportPendingRetry(long documentId) {
        try {
            coreGateway.recordRescanAttemptsForPending(documentId);
        } catch (RuntimeException ex) {
            log.warn("rescan retry report failed for document {}: {}", documentId, ex.getMessage());
        }
    }

    private void bookOne(long documentId, long projectId, Map<String, Object> target) {
        if (!(target.get("imageId") instanceof Number imageId)) {
            return;
        }
        Object summary = target.get("summary");
        matcher.matchAndBook(documentId, projectId, imageId.longValue(),
                summary == null ? null : String.valueOf(summary));
    }
}
