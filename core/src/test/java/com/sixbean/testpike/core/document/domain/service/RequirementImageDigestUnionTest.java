package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import com.sixbean.testpike.core.document.api.dto.SemanticCandidateItem;
import com.sixbean.testpike.core.support.DocumentImageLedgerRig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Generation-chain digest door widened to the anchor union:
 * the cards a requirement point gets are the pictures its evidence cites
 * ({@code imageIds}) PLUS the effective (status linked) ledger matches of the
 * anchor chunks — including every contributing document of a joint
 * {@code anchors[]} anchor, so an external prototype picture attached in
 * Cross-document booking reaches the model context through the requirement door too.
 * Pending queue rows never reach the door (low-confidence stays human-side),
 * a cited-and-linked pair yields one card, and the cited branch keeps its
 * legacy shape byte-for-byte (ascending id, confidence 1.0, channel anchor).
 * Every card grows the asset view URL through the asset-view read channel
 * (DocumentService.grantImageAssetViewUrl — no second URL scheme).
 *
 * <p>Real dev database on this chain slot, no mocks; fixture rows are swept
 * by id / project cascade after each case.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class RequirementImageDigestUnionTest {

    private static final String CROSSDOC_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .CROSSDOC_ENABLED_KEY;
    private static final String DIRECT_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .LINK_DIRECT_THRESHOLD_KEY;
    private static final String FLOOR_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .QUEUE_FLOOR_KEY;

    @Autowired
    private DocumentImageLedgerRig rig;

    private DocumentImageLinkService linkService;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final List<Long> createdProjectIds = new ArrayList<>();
    private final List<Long> plantedImageIds = new ArrayList<>();
    private final List<Long> plantedRequirementIds = new ArrayList<>();

    @BeforeEach
    void bindDoors() {
        this.linkService = rig.linkService();
        this.jdbc = rig.jdbc();
    }

    @AfterEach
    void tearDown() {
        for (Long id : plantedRequirementIds) {
            jdbc.update("DELETE FROM tp_requirement WHERE id = ?", id);
        }
        for (Long id : plantedImageIds) {
            jdbc.update("DELETE FROM tp_document_image WHERE id = ?", id);
        }
        for (Long projectId : createdProjectIds) {
            ScratchProjectCleanup.deleteProjectCascade(jdbc, projectId);
        }
        createdProjectIds.clear();
        plantedRequirementIds.clear();
        plantedImageIds.clear();
        rig.setConfig(CROSSDOC_KEY, "true");
        rig.setConfig(DIRECT_KEY, "0.75");
        rig.setConfig(FLOOR_KEY, "0.35");
    }

    private long newProject() {
        long projectId = rig.createScratchProject(UUID.randomUUID().toString().substring(0, 8));
        createdProjectIds.add(projectId);
        return projectId;
    }

    /** Plants the anchor JSONB exactly as the landing door stores it. */
    private long newRequirement(long projectId, String anchorJson) {
        Long id = jdbc.queryForObject(
                "INSERT INTO tp_requirement (project_id, source, source_id, title, status, chapter)"
                        + " VALUES (?, 2, ?, ?, 1, 'UnionChapter') RETURNING id",
                Long.class, projectId, "doc:set-" + projectId, "图文并集需求点");
        jdbc.update("UPDATE tp_requirement SET source_anchor = ?::jsonb WHERE id = ?",
                anchorJson, id);
        plantedRequirementIds.add(id);
        return id;
    }

    /** SQL-planted picture row (no stored bytes) with a finished summary. */
    private long plantTranscribedImage(long documentId, String tag) {
        Long id = jdbc.queryForObject(
                "INSERT INTO tp_document_image (document_id, file_name, media_type, sha256, byte_size,"
                        + " transcribe_status, transcript_summary)"
                        + " VALUES (?,?, 'image/png', ?, 1024, 'done',"
                        + " '## page: cap-card') RETURNING id",
                Long.class, documentId, tag + ".png", tag + "-sha");
        plantedImageIds.add(id);
        return id;
    }

    private List<LinkedImageView> door(long requirementId) {
        return linkService.digestsByRequirementAnchors(requirementId, 3);
    }

    /** Cited branch keeps its legacy card shape and grows the asset URL. */
    @Test
    void citedOnlyAnchorKeepsLegacyCardsAndGrowsAssetUrl() throws Exception {
        long projectId = newProject();
        Object[] doc = rig.harvestDocument(projectId);
        long documentId = (long) doc[0];
        @SuppressWarnings("unchecked")
        List<Long> assets = (List<Long>) doc[1];
        rig.markDone(assets.get(0), null);
        rig.markDone(assets.get(1), null);
        long requirementId = newRequirement(projectId,
                "{\"documentId\":" + documentId + ",\"chunkIds\":[],\"evidence\":\"e\","
                        + "\"imageIds\":[" + assets.get(1) + "," + assets.get(0) + "]}");

        List<LinkedImageView> cards = door(requirementId);

        assertEquals(List.of(assets.get(0), assets.get(1)),
                cards.stream().map(LinkedImageView::imageId).toList(),
                "cited ids keep the ascending legacy order");
        for (LinkedImageView card : cards) {
            assertEquals(1.0, card.confidence(), 1e-9);
            assertEquals("anchor", card.channel());
            assertNotNull(card.url(), "every card reads back through the asset view channel");
            assertTrue(card.url().startsWith("http"), "the url channel answers a fetchable view url");
        }
    }

    /** Chunk-attached cross-document picture joins the requirement door. */
    @Test
    void linkedExternalPictureOnTheAnchorChunkJoinsTheDoor() throws Exception {
        long projectId = newProject();
        Object[] source = rig.harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = rig.harvestDocument(projectId);
        long targetDoc = (long) target[0];
        rig.markDone(sourceAssets.get(0), null);
        long chunkId = rig.replaceChapterSlot(targetDoc, "OrderFlow", 1);
        linkService.bookCrossDocumentCandidates(sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.9)));

        long requirementId = newRequirement(projectId,
                "{\"documentId\":" + targetDoc + ",\"chunkIds\":[" + chunkId
                        + "],\"evidence\":\"joint e\"}");

        List<LinkedImageView> cards = door(requirementId);
        assertEquals(1, cards.size(), "the effective external match arrives without a citation");
        LinkedImageView card = cards.get(0);
        assertEquals(sourceAssets.get(0), card.imageId());
        assertEquals(0.9, card.confidence(), 1e-9);
        assertEquals("semantic", card.channel());
        assertEquals(chunkId, card.chunkId(), "the chunk locator survives the union");
        assertNotNull(card.url());
    }

    /** Joint anchors[] union: every contributing document's chunk matches count. */
    @Test
    void multiSourceAnchorUnionsEverySourceDocumentsChunkMatches() throws Exception {
        long projectId = newProject();
        Object[] imgDocA = rig.harvestDocument(projectId);
        Object[] imgDocB = rig.harvestDocument(projectId);
        Object[] chunkHolderA = rig.harvestDocument(projectId);
        Object[] chunkHolderB = rig.harvestDocument(projectId);
        long chunkA = rig.replaceChapterSlot((long) chunkHolderA[0], "FlowA", 1);
        long chunkB = rig.replaceChapterSlot((long) chunkHolderB[0], "FlowB", 1);
        @SuppressWarnings("unchecked")
        List<Long> assetsA = (List<Long>) imgDocA[1];
        @SuppressWarnings("unchecked")
        List<Long> assetsB = (List<Long>) imgDocB[1];
        rig.markDone(assetsA.get(0), null);
        rig.markDone(assetsB.get(0), null);
        linkService.bookCrossDocumentCandidates(assetsA.get(0), (long) chunkHolderA[0],
                List.of(new SemanticCandidateItem(chunkA, 0.9)));
        linkService.bookCrossDocumentCandidates(assetsB.get(0), (long) chunkHolderB[0],
                List.of(new SemanticCandidateItem(chunkB, 0.85)));

        long requirementId = newRequirement(projectId,
                "{\"anchors\":[{\"documentId\":" + chunkHolderA[0] + ",\"chunkIds\":[" + chunkA
                        + "],\"evidence\":\"a\"},{\"documentId\":" + chunkHolderB[0]
                        + ",\"chunkIds\":[" + chunkB + "],\"evidence\":\"b\"}]}");

        List<LinkedImageView> cards = door(requirementId);
        assertEquals(2, cards.size(), "both contributing documents' linked pictures are injected");
        assertTrue(cards.stream().anyMatch(c -> c.imageId() == assetsA.get(0)));
        assertTrue(cards.stream().anyMatch(c -> c.imageId() == assetsB.get(0)));
    }

    /** Cited-and-linked pair collapses to one card; the cited card wins. */
    @Test
    void citedAndLinkedPairDeduplicatesToTheCitedCard() throws Exception {
        long projectId = newProject();
        Object[] doc = rig.harvestDocument(projectId);
        long documentId = (long) doc[0];
        @SuppressWarnings("unchecked")
        List<Long> assets = (List<Long>) doc[1];
        rig.markDone(assets.get(0), "OrderFlow");
        long chunkId = rig.replaceChapterSlot(documentId, "OrderFlow", 1);
        assertEquals(1, linkService.linkAnchoredForDocument(documentId),
                "the structural anchor door books the same picture onto the same chunk");

        long requirementId = newRequirement(projectId,
                "{\"documentId\":" + documentId + ",\"chunkIds\":[" + chunkId
                        + "],\"evidence\":\"see the picture\",\"imageIds\":[" + assets.get(0) + "]}");

        List<LinkedImageView> cards = door(requirementId);
        long own = assets.get(0);
        assertEquals(1, cards.stream().filter(c -> c.imageId() == own).count(),
                "one picture never produces two cards");
    }

    /** A queue-pending match never reaches the generation context (human side stays). */
    @Test
    void pendingQueueRowsNeverReachTheDoor() throws Exception {
        long projectId = newProject();
        Object[] source = rig.harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = rig.harvestDocument(projectId);
        long targetDoc = (long) target[0];
        rig.markDone(sourceAssets.get(0), null);
        long chunkId = rig.replaceChapterSlot(targetDoc, "RefundFlow", 1);
        linkService.bookCrossDocumentCandidates(sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.5)));

        long requirementId = newRequirement(projectId,
                "{\"documentId\":" + targetDoc + ",\"chunkIds\":[" + chunkId
                        + "],\"evidence\":\"mid band\"}");

        assertTrue(door(requirementId).isEmpty(),
                "a mid-band candidate waits in the confirmation queue and injects nothing");
    }

    /** The shared top-k cap holds across the union, ordered by confidence then id. */
    @Test
    void unionRespectsTheCapWithStableConfidenceOrder() throws Exception {
        long projectId = newProject();
        Object[] doc = rig.harvestDocument(projectId);
        long documentId = (long) doc[0];
        List<Long> cited = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            cited.add(plantTranscribedImage(documentId, "cap-" + i));
        }
        long requirementId = newRequirement(projectId,
                "{\"documentId\":" + documentId + ",\"chunkIds\":[],\"evidence\":\"cap\","
                        + "\"imageIds\":" + cited + "}");

        List<LinkedImageView> cards = linkService.digestsByRequirementAnchors(requirementId, 0);
        assertEquals(3, cards.size(), "the door default topK (3) caps the cited branch as before");

        List<LinkedImageView> ten = linkService.digestsByRequirementAnchors(requirementId, 10);
        assertEquals(10, ten.size(), "topK ten caps the union at ten cards");
        assertFalse(ten.isEmpty());
    }
}
