package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.domain.component.PrototypeAnchorCitations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Adoption-time consumption of cited prototype-picture anchors.
 *
 * <p>The Map-round context already ships picture cards carrying
 * {@code [img#IMAGE_ID]} references (fusion component) and the model may
 * cite them inside a requirement point's verbatim evidence. Landing a
 * preview item must therefore read those citations back, keep only images
 * that really belong to the same document (a citation to a foreign or
 * unknown image id is dropped, never hard-attached), and store the surviving
 * ids as an extra {@code imageIds} branch on the requirement row's evidence
 * anchor JSONB — no new table, and the pre-existing key set documentId /
 * chunkIds / evidence stays byte-identical when nothing is cited (zero drift
 * for the pdf / md / pictureless flows).
 *
 * <p>Runs against the real dev database — no mocks. Fixture rows are built
 * per test and swept by id; shipped baseline tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class DocumentRequirementAnchorImageTest {

    @Autowired
    private DocumentExtractionTestRig rig;

    /** Image rows planted by the running test, swept by id after each case. */
    private final List<Long> plantedImageIds = new ArrayList<>();
    /** Extra fixture docs (besides the rig slot) built by the running test. */
    private final List<Long> extraDocIds = new ArrayList<>();

    @AfterEach
    void cleanUpFixtures() {
        ExtractionPreviewFixtures.deleteByIds(rig.jdbcTemplate, "tp_document_image", plantedImageIds);
        ExtractionPreviewFixtures.deleteByIds(rig.jdbcTemplate, "tp_document", extraDocIds);
        rig.cleanDocs();
    }

    /** One preview item through the very same write-back -> confirm doors production uses. */
    private void landOneItem(long docId, String title, String evidence, long chunkId) {
        String token = UUID.randomUUID().toString();
        ExtractionPreviewFixtures.armExtracting(rig.jdbcTemplate, docId, token);
        rig.extractionService.writeExtractionResult(docId, List.of(
                new ExtractionItem(0, title, "验收标准", "章一", 0.9, false, null, evidence, chunkId)), token);
        rig.extractionService.confirmAllExtraction(1L, docId);
    }

    private Map<String, Object> anchorOf(long docId, String title) {
        String raw = rig.jdbcTemplate.queryForObject(
                "SELECT source_anchor::text FROM tp_requirement WHERE source_id = ? AND title = ?",
                String.class, "doc:" + docId, title);
        assertNotNull(raw, "landed row must carry an evidence anchor");
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                    });
        } catch (Exception e) {
            throw new IllegalStateException("anchor column is not valid JSON: " + raw, e);
        }
    }

    /** Fixture doc built first so picture rows can be planted before the write-back. */
    private long newDocWithImages(String projectPrefix) {
        ExtractionPreviewFixtures.Docs docs = ExtractionPreviewFixtures.preparingDoc(
                projectPrefix, rig.projectService, rig.documentService, rig.jdbcTemplate);
        rig.adoptDocs(docs);
        return docs.docId();
    }

    private long newSecondaryDoc(String projectPrefix) {
        ExtractionPreviewFixtures.Docs docs = ExtractionPreviewFixtures.preparingDoc(
                projectPrefix, rig.projectService, rig.documentService, rig.jdbcTemplate);
        extraDocIds.add(docs.docId());
        return docs.docId();
    }

    private long insertImage(long documentId, String name) {
        Long id = rig.jdbcTemplate.query(
                "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256, byte_size)"
                        + " VALUES (?,?,?,?,?) RETURNING id",
                rs -> rs.next() ? rs.getLong(1) : null,
                documentId, name + ".png", "image/png", ExtractionPreviewFixtures.sha64(name), 1024L);
        assertTrue(id != null && id > 0, "image asset row must be planted");
        plantedImageIds.add(id);
        return id;
    }

    @SuppressWarnings("unchecked")
    private static List<Long> imageIds(Map<String, Object> anchor) {
        List<Number> raw = (List<Number>) anchor.get("imageIds");
        return raw == null ? null : raw.stream().map(Number::longValue).toList();
    }

    /** Cited ids land sorted ascending as an extra branch, evidence stays verbatim. */
    @Test
    void citedImageIdsAreStoredOnTheLandedAnchor() {
        long docId = newDocWithImages("图文锚注入项目");
        long first = insertImage(docId, "proto-a");
        long second = insertImage(docId, "proto-b");
        String evidence = "登录页字段校验提示见 [img#" + second + "] 与 [img#" + first + "] 两张原型";
        landOneItem(docId, "带图需求点甲", evidence, 4101L);
        Map<String, Object> anchor = anchorOf(docId, "带图需求点甲");
        assertEquals(List.of(first, second), imageIds(anchor),
                "citations must be attributed, deduped and sorted onto imageIds");
        assertEquals(evidence, anchor.get("evidence"), "evidence stays verbatim, tokens included");
        assertFalse(((List<Number>) anchor.get("chunkIds")).isEmpty(), "legacy chunkIds branch unchanged");
    }

    /** Nothing cited: the anchor keeps exactly the three legacy keys (zero drift). */
    @Test
    void citationFreeEvidenceKeepsTheLegacyKeyShape() {
        long docId = newDocWithImages("图文锚零漂移项目");
        landOneItem(docId, "无图需求点乙", "纯文字摘录，没有引用任何原型图", 4102L);
        Map<String, Object> anchor = anchorOf(docId, "无图需求点乙");
        assertFalse(anchor.containsKey("imageIds"), "no citation must not grow a new key on the JSONB");
        assertEquals(3, anchor.size(), "legacy shape is exactly documentId/chunkIds/evidence");
    }

    /** A citation to an image of another document is dropped, never hard-attached. */
    @Test
    void foreignImageCitationIsDroppedNotHardAttached() {
        long docId = newDocWithImages("图文锚主项目");
        long foreign = insertImage(newSecondaryDoc("图文锚外项目"), "proto-foreign");
        landOneItem(docId, "越权图锚需求点", "引用了别的文档的原型 [img#" + foreign + "]", 4103L);
        Map<String, Object> anchor = anchorOf(docId, "越权图锚需求点");
        assertFalse(anchor.containsKey("imageIds"),
                "a dropped foreign citation must leave no empty key behind");
        assertEquals(4103L, ((List<Number>) anchor.get("chunkIds")).get(0).longValue(),
                "the row still lands through the normal chunk anchor");
    }

    /** The same picture cited twice collapses to one stored id. */
    @Test
    void duplicateCitationsCollapseToOneImageId() {
        long docId = newDocWithImages("图文锚去重项目");
        long image = insertImage(docId, "proto-dup");
        landOneItem(docId, "重复图锚需求点", "[img#" + image + "] 与 [img#" + image + "] 同页", 4104L);
        assertEquals(List.of(image), imageIds(anchorOf(docId, "重复图锚需求点")));
    }

    /** A real chunk row so tp_document_image_link's FK resolves. */
    private long insertChunk(long documentId, int seq) {
        rig.jdbcTemplate.update(
                "INSERT INTO tp_document_chunk (document_id, chapter, seq, content, token_est)"
                        + " VALUES (?, ?, ?, ?, ?)",
                documentId, "章" + seq, seq, "body of chunk " + seq, 40);
        return rig.jdbcTemplate.queryForObject(
                "SELECT id FROM tp_document_chunk WHERE document_id = ? AND seq = ?",
                Long.class, documentId, seq);
    }

    private void insertLink(long documentId, long chunkId, long imageId,
                            String channel, String status, double confidence) {
        rig.jdbcTemplate.update(
                "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id,"
                        + " channel, confidence, status) VALUES (?,?,?,?,?,?)",
                imageId, chunkId, documentId, channel, confidence, status);
    }

    /** Live gap: in-budget cards carry no [img#] token, so the
     * requirement's own chunk link must backfill imageIds on landing — the
     * stage-2 picture plane may not depend on the model choosing to cite. */
    @Test
    void effectiveChunkLinkBackfillsImageIdsWithoutModelCitations() {
        long docId = newDocWithImages("图文回填项目");
        long chunk = insertChunk(docId, 4105);
        long image = insertImage(docId, "proto-backfill");
        insertLink(docId, chunk, image, "anchor", "linked", 1.0);
        landOneItem(docId, "回填图锚需求点", "费率输入框失焦即校验并以红字提示超出区间", chunk);
        assertEquals(List.of(image), imageIds(anchorOf(docId, "回填图锚需求点")),
                "an effective chunk picture link must reach the landed anchor even uncited");
    }

    /** Pending candidates never reach the anchor: only ledger-confirmed rows. */
    @Test
    void pendingLinksAreNotBackfilledBeforeConfirmation() {
        long docId = newDocWithImages("图文待确认项目");
        long chunk = insertChunk(docId, 4106);
        long image = insertImage(docId, "proto-pending");
        insertLink(docId, chunk, image, "semantic", "pending_confirm", 0.7);
        landOneItem(docId, "待确认图需求点", "纯文字摘录未确认", chunk);
        assertFalse(anchorOf(docId, "待确认图需求点").containsKey("imageIds"),
                "an unconfirmed match must not hard-attach onto the requirement");
    }

    /** Citations and chunk links merge into one deduped, ascending id set. */
    @Test
    void citationsAndChunkLinksMergeDedupedAscending() {
        long docId = newDocWithImages("图文并集项目");
        long chunk = insertChunk(docId, 4107);
        long cited = insertImage(docId, "proto-cited");
        long linked = insertImage(docId, "proto-linked");
        insertLink(docId, chunk, linked, "anchor", "linked", 1.0);
        insertLink(docId, chunk, linked, "semantic", "linked", 0.9);
        landOneItem(docId, "并集图锚需求点", "见 [img#" + cited + "] 引用与同块匹配", chunk);
        assertEquals(List.of(cited, linked).stream().sorted().toList(),
                imageIds(anchorOf(docId, "并集图锚需求点")),
                "cited and link-backfilled ids fold to one ascending distinct set");
    }

    /** Pure parse rules of the citation reader: malformed shapes and overflow never leak through. */
    @Test
    void citationParserRejectsMalformedAndOverflowTokens() {
        assertEquals(List.of(), PrototypeAnchorCitations.parse(null));
        assertEquals(List.of(), PrototypeAnchorCitations.parse(""));
        assertEquals(List.of(), PrototypeAnchorCitations.parse("[img#] [img#abc] [IMG#12] [img 12]"));
        assertEquals(List.of(), PrototypeAnchorCitations.parse("[img#92233720368547758071234]"));
        assertEquals(List.of(7L, 12L), PrototypeAnchorCitations.parse("[img#12] 正文 [img#7] [img#12]"));
    }
}
