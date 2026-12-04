package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Requirement-anchored picture digest read door (steps visual enhancement,
 * core side of the stage-2 context plane).
 *
 * <p>A landed requirement keeps cited prototype assets as an
 * {@code imageIds} branch on its evidence anchor JSONB. The case-generation
 * stage needs those very summaries without learning anything about anchors,
 * so this single door resolves requirementId -> cited ids -> transcribed
 * digest cards, reusing the same asset rows the chunk-level door reads.
 * Unknown ids, untranscribed rows and blank summaries contribute nothing —
 * a stale citation never blocks generation, it simply injects fewer cards.
 *
 * <p>Runs against the real dev database — no mocks. Fixture rows are built
 * per test through the production write-back doors and swept by id; shipped
 * baseline tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class RequirementAnchoredImageDigestTest {

    @Autowired
    private DocumentExtractionTestRig rig;

    @Autowired
    private com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService linkService;

    private final List<Long> plantedImageIds = new ArrayList<>();

    @AfterEach
    void cleanUpFixtures() {
        ExtractionPreviewFixtures.deleteByIds(rig.jdbcTemplate, "tp_document_image", plantedImageIds);
        rig.cleanDocs();
    }

    private long newDoc() {
        var docs = ExtractionPreviewFixtures.preparingDoc(
                "需求图摘要项目", rig.projectService, rig.documentService, rig.jdbcTemplate);
        rig.adoptDocs(docs);
        return docs.docId();
    }

    /** Plants a transcribed picture asset and returns its id. */
    private long insertDoneImage(long documentId, String name, String summary) {
        Long id = rig.jdbcTemplate.query(
                "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256, byte_size,"
                        + " anchor_heading, transcribe_status, transcript_summary)"
                        + " VALUES (?,?,?,?,?,?, 'done', ?) RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null,
                documentId, name + ".png", "image/png", ExtractionPreviewFixtures.sha64(name), 1024L, name, summary);
        assertNotNull(id, "image asset row must be planted");
        plantedImageIds.add(id);
        return id;
    }

    /** Sends one preview item through the production write-back -> confirm doors. */
    private long landRequirement(long docId, String title, String evidence, long chunkId) {
        String token = UUID.randomUUID().toString();
        ExtractionPreviewFixtures.armExtracting(rig.jdbcTemplate, docId, token);
        rig.extractionService.writeExtractionResult(docId, List.of(
                new ExtractionItem(0, title, "验收标准", "章一", 0.9, false, null, evidence, chunkId)), token);
        rig.extractionService.confirmAllExtraction(1L, docId);
        return rig.jdbcTemplate.queryForObject(
                "SELECT id FROM tp_requirement WHERE source_id = ? AND title = ?",
                Long.class, "doc:" + docId, title);
    }

    /** Cited, transcribed assets come back as digest cards on the anchor channel. */
    @Test
    void citedTranscribedImagesReturnDigestCards() {
        long docId = newDoc();
        long cited = insertDoneImage(docId, "proto-login", "登录页：用户名/密码输入框，校验提示「必填」");
        insertDoneImage(docId, "proto-uncited", "未被引用的页面");
        long requirementId = landRequirement(docId, "摘要读取需求甲",
                "登录页校验见 [img#" + cited + "]", 5101L);
        List<LinkedImageView> rows = linkService.digestsByRequirementAnchors(requirementId, 5);
        assertEquals(1, rows.size(), "only the cited asset rides the stage-2 context");
        LinkedImageView row = rows.get(0);
        assertEquals(cited, row.imageId());
        assertEquals("proto-login", row.anchorHeading());
        assertTrue(row.summary().contains("必填"), "the structured digest text passes through intact");
        assertEquals("anchor", row.channel());
        assertEquals(1.0, row.confidence(), 1e-9);
    }

    /** Unknown or removed cited ids contribute nothing — never an exception. */
    @Test
    void staleOrForeignCitationsContributeNothing() {
        long docId = newDoc();
        long planted = insertDoneImage(docId, "proto-gone", "即将删除的页面");
        long requirementId = landRequirement(docId, "摘要读取需求乙",
                "页面见 [img#" + planted + "] 与 [img#" + 999999999999L + "]", 5102L);
        rig.jdbcTemplate.update("DELETE FROM tp_document_image WHERE id = ?", planted);
        plantedImageIds.remove(planted);
        assertEquals(List.of(), linkService.digestsByRequirementAnchors(requirementId, 5));
    }

    /** A pictureless requirement (no imageIds branch) reads as empty, no door error. */
    @Test
    void picturelessRequirementStaysEmpty() {
        long docId = newDoc();
        long requirementId = landRequirement(docId, "摘要读取需求丙", "纯文字需求无原型图", 5103L);
        assertEquals(List.of(), linkService.digestsByRequirementAnchors(requirementId, 5));
    }

    /** Cards come sorted ascending, capped by topK; a non-positive topK falls back to the door default. */
    @Test
    void cardsAreSortedAndCappedWithHonestFallback() {
        long docId = newDoc();
        long a = insertDoneImage(docId, "proto-a1", "甲页面摘要");
        long b = insertDoneImage(docId, "proto-b2", "乙页面摘要");
        long c = insertDoneImage(docId, "proto-c3", "丙页面摘要");
        long requirementId = landRequirement(docId, "摘要读取需求丁",
                "三页见 [img#" + c + "][img#" + a + "][img#" + b + "]", 5104L);
        assertEquals(List.of(a, b), linkService.digestsByRequirementAnchors(requirementId, 2).stream()
                .map(LinkedImageView::imageId).toList(), "ascending order, capped at topK");
        assertEquals(3, linkService.digestsByRequirementAnchors(requirementId, 0).size(),
                "non-positive topK falls back to the door default, never an error");
    }
}
