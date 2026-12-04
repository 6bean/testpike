package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Idempotent sweep entry for the anchor direct-link leg. Why this class
 * exists: the transcription write-back door lives in DocumentServiceImpl
 * (shared hot file), and the matching leg must not hook into it — instead the
 * scheduler (and the tests) call sweepOnce(), which re-discovers documents
 * that already own a transcribed, anchored picture without an anchor link row
 * and runs the direct-link leg for them (DocumentExtractStallSweeper
 * precedent: discovery is a query, not a call-site).
 * <p>The business body is unconditional so every consumer (scheduler, admin
 * bridge, tests) can inject it; the @ConditionalOnProperty switch lives only
 * on the separate scheduler class (residency-cleanup precedent).
 */
@Component
public class DocumentImageMatchScanner {

    private static final Logger log = LoggerFactory.getLogger(DocumentImageMatchScanner.class);

    private final NamedParameterJdbcTemplate namedJdbc;
    private final DocumentImageLinkService linkService;

    public DocumentImageMatchScanner(NamedParameterJdbcTemplate namedJdbc,
                                     DocumentImageLinkService linkService) {
        this.namedJdbc = namedJdbc;
        this.linkService = linkService;
    }

    /**
     * Finds documents with at least one done, anchored asset still missing an
     * anchor link row and books the structural links. Fail-soft per document:
     * one poisoned document must not stop the rest of the sweep.
     *
     * @return number of documents the sweep covered this run
     */
    public int sweepOnce() {
        List<Long> documents = namedJdbc.queryForList(
                "SELECT DISTINCT i.document_id FROM tp_document_image i"
                        + " WHERE i.transcribe_status = 'done' AND i.anchor_heading IS NOT NULL"
                        + " AND NOT EXISTS (SELECT 1 FROM tp_document_image_link l"
                        + " WHERE l.image_id = i.id AND l.channel = 'anchor')",
                new MapSqlParameterSource(), Long.class);
        int covered = 0;
        for (Long documentId : documents) {
            try {
                linkService.linkAnchoredForDocument(documentId);
                covered++;
            } catch (RuntimeException ex) {
                log.error("anchor direct-link failed for document {}, left for the next sweep",
                        documentId, ex);
            }
        }
        return covered;
    }
}
