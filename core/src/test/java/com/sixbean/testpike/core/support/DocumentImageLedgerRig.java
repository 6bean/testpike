package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxImageFixture;
import com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Single-source rig for picture-text ledger test families (R40): project
 * creation, two-picture .docx harvesting, transcription marking, chapter
 * slot pinning and hot-config writes exist once here so the ledger test
 * families stay thin and never drift apart in fixture semantics.
 */
@Component
public class DocumentImageLedgerRig {

    private final DocumentImageLinkService linkService;
    private final DocumentService documentService;
    private final ProjectService projectService;
    private final JdbcTemplate jdbcTemplate;
    private final ConfigCacheHolder configCache;

    public DocumentImageLedgerRig(DocumentImageLinkService linkService,
                                  DocumentService documentService,
                                  ProjectService projectService,
                                  JdbcTemplate jdbcTemplate,
                                  ConfigCacheHolder configCache) {
        this.linkService = linkService;
        this.documentService = documentService;
        this.projectService = projectService;
        this.jdbcTemplate = jdbcTemplate;
        this.configCache = configCache;
    }

    public DocumentImageLinkService linkService() {
        return linkService;
    }

    public DocumentService documentService() {
        return documentService;
    }

    public ProjectService projectService() {
        return projectService;
    }

    public JdbcTemplate jdbc() {
        return jdbcTemplate;
    }

    public ConfigCacheHolder configCache() {
        return configCache;
    }

    /** Scratch project owned by account 1; callers register it for cascade cleanup. */
    public long createScratchProject(String tag) {
        return projectService.create(1L,
                new ProjectCreateInput("ledger-" + tag, tag, "zh-CN", "P1", null));
    }

    /** Uploads a two-picture .docx and returns (documentId, assetIds by paragraph order). */
    public Object[] harvestDocument(long projectId) throws Exception {
        String code = UUID.randomUUID().toString().substring(0, 8);
        byte[] alpha = DocxImageFixture.png(32, 32, 0x204060);
        byte[] beta = DocxImageFixture.png(64, 48, 0x604020);
        DocumentInfo doc = documentService.upload(1L, projectId,
                "proto-" + code + ".docx", DocxImageFixture.checkoutFlow(alpha, beta), null);
        List<Long> assetIds = jdbcTemplate.queryForList(
                "SELECT id FROM tp_document_image WHERE document_id = ? ORDER BY para_index",
                Long.class, doc.id());
        return new Object[] {doc.id(), assetIds};
    }

    /** Marks a picture transcribed; the heading may stay null for semantic-only fixtures. */
    public void markDone(long assetId, String anchorHeading) {
        jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status='done',"
                        + " transcript_summary='## page: checkout\\n- fields: qty, pay method',"
                        + " anchor_heading = ? WHERE id = ?", anchorHeading, assetId);
    }

    /** Pins one chapter slot of a parsed document and returns the fresh chunk id. */
    public long replaceChapterSlot(long documentId, String chapter, int seq) {
        return ChapterSlotFixture.replaceSlot(jdbcTemplate, documentId, chapter, seq);
    }

    /** Hot-config write through the shared cache door: DB row plus in-memory sync. */
    public void setConfig(String key, String value) {
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = ?",
                value, key);
        configCache.put(key, value);
    }
}
