package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.AnchorRequiredSwitchFixture;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Shared collaborator wiring for the document-extraction test family (R40
 * single source). Every extraction test previously re-declared the identical
 * @Autowired cluster (extraction/document/project services, jdbc, redis), so
 * the wiring block existed twice in the tree. Tests now autowire this rig and
 * read the collaborators off it; the wiring lives in exactly one place.
 * <p>Picked up by the component scan of {@code CoreApplication} because the
 * rig sits inside the scanned test package of the same root — no extra config.
 */
@Component
class DocumentExtractionTestRig {

    final DocumentExtractionService extractionService;
    final DocumentService documentService;
    final ProjectService projectService;
    final JdbcTemplate jdbcTemplate;
    final StringRedisTemplate redis;
    final ConfigService configService;

    DocumentExtractionTestRig(DocumentExtractionService extractionService,
            DocumentService documentService,
            ProjectService projectService,
            JdbcTemplate jdbcTemplate,
            StringRedisTemplate redis,
            ConfigService configService) {
        this.extractionService = extractionService;
        this.documentService = documentService;
        this.projectService = projectService;
        this.jdbcTemplate = jdbcTemplate;
        this.redis = redis;
        this.configService = configService;
    }

    /**
     * Per-test fixture slot: the project/doc rows the running test built and
     * must sweep by id afterwards (R37 baseline duty). Tracked on the rig so
     * the adopt-and-clean lifecycle exists once for the whole family instead
     * of being re-declared per test class (R40).
     */
    Long projectId;
    Long docId;

    /** Register the fixture rows built by a preparing helper for later cleanup. */
    void adoptDocs(ExtractionPreviewFixtures.Docs docs) {
        this.projectId = docs.projectId();
        this.docId = docs.docId();
    }

    /**
     * Synthetic tail-window ledger anchor (R40): the task-event tail readers
     * key on the document id string only, so tail tests mint a fresh anchor
     * per case instead of re-declaring the same generator in each class.
     */
    private Long eventAnchorId;

    /** Mint and remember a fresh synthetic document-id anchor for a tail case. */
    long freshEventAnchor() {
        eventAnchorId = System.currentTimeMillis() * 31
                + Math.floorMod(eventAnchorId == null ? 0 : eventAnchorId.hashCode(), 7);
        return eventAnchorId;
    }

    /**
     * Sweep the task-event rows written for the last minted anchor under the
     * given job kind; safe when no anchor was minted.
     */
    void purgeEventTail(String jobKind) {
        if (eventAnchorId != null) {
            jdbcTemplate.update(
                    "DELETE FROM tp_ai_task_event WHERE job_kind=? AND job_ref=?",
                    jobKind, String.valueOf(eventAnchorId));
            eventAnchorId = null;
        }
    }

    /**
     * Insert {@code rows} synthetic task-event rows for one tail case through
     * the single fixture writer: the INSERT shape, column order and run-token
     * semantics exist once here (R40); each tail class only supplies its job
     * kind, the per-row level strategy and the summary label prefix.
     */
    void landTaskEvents(String jobKind, long documentId, String token, int rows,
            java.util.function.IntFunction<String> levelOf, String summaryPrefix) {
        for (int i = 1; i <= rows; i++) {
            jdbcTemplate.update("INSERT INTO tp_ai_task_event"
                            + " (job_kind, job_ref, run_token, level, summary, detail)"
                            + " VALUES (?,?,?,?,?,?)",
                    jobKind, String.valueOf(documentId), token,
                    levelOf.apply(i), summaryPrefix + i, "{\"seq\":" + i + "}");
        }
    }

    /** Sweep the fixture rows this test adopted; safe when nothing was adopted. */
    void cleanDocs() {
        ExtractionPreviewFixtures.cleanDocsFixtures(jdbcTemplate, projectId, docId);
        docId = null;
        projectId = null;
    }

    /**
     * Flip the evidence-anchor gate switch through the single fixture writer so
     * the key and its shipped description stay in one place.
     */
    void setAnchorSwitch(String value) {
        AnchorRequiredSwitchFixture.set(jdbcTemplate, configService, value);
    }

    /**
     * Teardown used by every class in this family: sweep the adopted rows and
     * restore the anchor switch to its factory value. Declared once instead of
     * copied into each test class.
     */
    void restoreFixtureState() {
        cleanDocs();
        setAnchorSwitch("true");
    }

    /**
     * Build a project plus one document parked in the extracting state, write
     * the given items through the real service and register the rows for
     * teardown. The label names the scenario so failures stay readable.
     */
    void preparingExtractedDoc(String label, List<ExtractionItem> items) {
        String token = java.util.UUID.randomUUID().toString();
        ExtractionPreviewFixtures.Docs docs = ExtractionPreviewFixtures.preparingDoc(
                label, projectService, documentService, jdbcTemplate);
        adoptDocs(docs);
        ExtractionPreviewFixtures.armExtracting(jdbcTemplate, docs.docId(), token);
        extractionService.writeExtractionResult(docs.docId(), items, token);
    }
}
