package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt;
import com.sixbean.testpike.core.document.api.dto.SemanticCandidateItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-document picture-text booking door: confidence stratification for
 * pictures matched against another document's chapters inside one project.
 * Real dev database on this chain slot, no mocks; cleanup deletes only rows
 * created here. The ruling's acceptance anchors: a high-confidence external
 * picture links without a human step and feeds the target document's
 * digests, a mid-band candidate waits in the confirmation queue of the
 * target document, a below-floor candidate never reaches the ledger, and
 * same-document pairs keep the queue-only semantics untouched.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class CrossDocumentImageLinkLedgerTest {

    private static final String FLOOR_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .QUEUE_FLOOR_KEY;
    private static final String DIRECT_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .LINK_DIRECT_THRESHOLD_KEY;
    private static final String CROSSDOC_KEY =
            com.sixbean.testpike.core.document.domain.service.impl.DocumentImageLinkServiceImpl
                    .CROSSDOC_ENABLED_KEY;

    @Autowired
    private com.sixbean.testpike.core.support.DocumentImageLedgerRig rig;

    private DocumentImageLinkService linkService;
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private final java.util.List<Long> createdProjectIds = new java.util.ArrayList<>();

    @org.junit.jupiter.api.BeforeEach
    void bindRigDoors() {
        this.linkService = rig.linkService();
        this.jdbcTemplate = rig.jdbc();
    }

    /** Creates a scratch project owned by account 1, registered for cascade cleanup. */
    private long newProject() {
        long projectId = rig.createScratchProject(
                java.util.UUID.randomUUID().toString().substring(0, 8));
        createdProjectIds.add(projectId);
        return projectId;
    }

    /** Uploads a two-picture .docx and returns (documentId, assetIds). */
    private Object[] harvestDocument(long projectId) throws Exception {
        return rig.harvestDocument(projectId);
    }

    private long insertChunk(long documentId, String chapter, int seq) {
        return rig.replaceChapterSlot(documentId, chapter, seq);
    }

    private void markDone(long assetId) {
        rig.markDone(assetId, null);
    }

    private java.util.Map<String, Object> semanticRow(long imageId, long chunkId) {
        return jdbcTemplate.queryForMap(
                "SELECT document_id, status, confidence FROM tp_document_image_link"
                        + " WHERE image_id = ? AND chunk_id = ? AND channel = 'semantic'",
                imageId, chunkId);
    }

    @AfterEach
    void tearDown() {
        for (Long projectId : createdProjectIds) {
            ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, projectId);
        }
        createdProjectIds.clear();
        rig.setConfig(FLOOR_KEY, "0.35");
        rig.setConfig(DIRECT_KEY, "0.75");
        rig.setConfig(CROSSDOC_KEY, "true");
    }

    @Test
    void highConfidenceCrossDocumentPairLinksDirectlyAndServesTargetDigest() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        long sourceDoc = (long) source[0];
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        markDone(sourceAssets.get(0));
        long chunkId = insertChunk(targetDoc, "OrderFlow", 1);
        assertTrue(sourceDoc != targetDoc, "the fixture really spans two documents");

        SemanticBookingReceipt receipt = linkService.bookCrossDocumentCandidates(
                sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.9)));

        assertEquals(1, receipt.booked(), "high band links without a human step");
        var row = semanticRow(sourceAssets.get(0), chunkId);
        assertEquals("linked", row.get("status"), "direct band auto-links");
        assertEquals(targetDoc, ((Number) row.get("document_id")).longValue(),
                "the ledger row is owned by the target document");
        List<LinkedImageView> views = linkService.linkedDigestsByChunk(targetDoc, 3);
        assertTrue(views.stream().anyMatch(v -> v.imageId() == sourceAssets.get(0)),
                "the linked external picture feeds the target document's digests");
    }

    /** Outbound exclusion door: the joint fold asks how many effective links a
     * document's OWN pictures point outward to other documents. Only
     * 'linked' rows (digest injection actually happens there) count;
     * pending queue rows and the target side's inbound view stay out. */
    @Test
    void outboundDoorCountsOnlyEffectiveLinkedRowsOwnedByTheSourceDocument() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        long sourceDoc = (long) source[0];
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        markDone(sourceAssets.get(0));
        markDone(sourceAssets.get(1));
        long directChunk = insertChunk(targetDoc, "OrderFlow", 1);
        long midChunk = insertChunk(targetDoc, "PaymentFlow", 2);

        assertEquals(0, linkService.countOutboundCrossDocLinks(sourceDoc),
                "no booking yet means nothing to exclude");

        linkService.bookCrossDocumentCandidates(sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(directChunk, 0.9)));
        linkService.bookCrossDocumentCandidates(sourceAssets.get(1), targetDoc,
                List.of(new SemanticCandidateItem(midChunk, 0.5)));

        assertEquals(1, linkService.countOutboundCrossDocLinks(sourceDoc),
                "the direct-band linked row counts, the pending queue row does not");
        assertEquals(0, linkService.countOutboundCrossDocLinks(targetDoc),
                "inbound links never exclude the target document from the fold");

        long linkId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_document_image_link WHERE image_id = ? AND chunk_id = ?",
                Long.class, sourceAssets.get(1), midChunk);
        linkService.confirm(targetDoc, linkId);
        assertEquals(2, linkService.countOutboundCrossDocLinks(sourceDoc),
                "a human-confirmed mid-band link feeds digests too, so it counts from the moment it takes effect");
    }

    @Test
    void midBandCrossDocumentCandidateWaitsInTargetQueueAndOneClickLinks() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        markDone(sourceAssets.get(0));
        long chunkId = insertChunk(targetDoc, "RefundFlow", 1);

        SemanticBookingReceipt receipt = linkService.bookCrossDocumentCandidates(
                sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.5)));

        assertEquals(1, receipt.booked(), "mid band books one queue row");
        var row = semanticRow(sourceAssets.get(0), chunkId);
        assertEquals("pending_confirm", row.get("status"),
                "floor..direct waits in the confirmation queue, never hard-linked");
        long linkId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_document_image_link WHERE image_id = ? AND chunk_id = ?",
                Long.class, sourceAssets.get(0), chunkId);
        linkService.confirm(targetDoc, linkId);
        assertEquals("linked", semanticRow(sourceAssets.get(0), chunkId).get("status"),
                "one click in the target document's queue takes effect");
    }

    @Test
    void belowFloorCrossDocumentCandidateNeverReachesTheLedger() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        long chunkId = insertChunk(targetDoc, "IdleFlow", 1);

        SemanticBookingReceipt receipt = linkService.bookCrossDocumentCandidates(
                sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.2)));

        assertEquals(1, receipt.belowFloor(), "below the queue floor the candidate is counted");
        assertEquals(0, receipt.booked(), "and nothing is booked silently");
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, sourceAssets.get(0));
        assertEquals(0, rows, "no row may exist for a below-floor pair");
    }

    @Test
    void sameDocumentPairKeepsTheQueueOnlySemantics() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        long sourceDoc = (long) source[0];
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        markDone(sourceAssets.get(0));
        long chunkId = insertChunk(sourceDoc, "CheckoutFlow", 1);

        linkService.bookCrossDocumentCandidates(sourceAssets.get(0), sourceDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.95)));

        assertEquals("pending_confirm", semanticRow(sourceAssets.get(0), chunkId).get("status"),
                "same-document high scores must not auto-link through this door");
    }

    @Test
    void crossProjectPairIsRefusedNamingBothSides() throws Exception {
        long projectA = newProject();
        Object[] source = harvestDocument(projectA);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        long projectB = newProject();
        Object[] foreign = harvestDocument(projectB);
        long foreignDoc = (long) foreign[0];

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> linkService.bookCrossDocumentCandidates(sourceAssets.get(0), foreignDoc,
                        List.of(new SemanticCandidateItem(
                                insertChunk(foreignDoc, "ForeignFlow", 1), 0.9))));
        assertTrue(refusal.getMessage().contains(String.valueOf(foreignDoc)),
                "the refusal names the target document");
        assertTrue(refusal.getMessage().contains("文档集"),
                "and points at the document-set entry that would make them comparable");
    }

    @Test
    void disabledSwitchRefusesWithTheParameterNameAndEntryPath() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        long chunkId = insertChunk(targetDoc, "OffFlow", 1);
        rig.setConfig(CROSSDOC_KEY, "false");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> linkService.bookCrossDocumentCandidates(sourceAssets.get(0), targetDoc,
                        List.of(new SemanticCandidateItem(chunkId, 0.9))));
        assertTrue(refusal.getMessage().contains(CROSSDOC_KEY),
                "the refusal names the switch key");
        assertTrue(refusal.getMessage().contains("系统设置"),
                "and the literal settings entry where it opens");
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, sourceAssets.get(0));
        assertEquals(0, rows, "the closed switch books nothing");
    }

    @Test
    void chunkOutsideTheNamedTargetIsCountedRejectedWhileTheBatchContinues() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        long sourceDoc = (long) source[0];
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        long foreignChunk = insertChunk(sourceDoc, "StrayFlow", 2);
        long wantedChunk = insertChunk(targetDoc, "KeptFlow", 1);

        SemanticBookingReceipt receipt = linkService.bookCrossDocumentCandidates(
                sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(foreignChunk, 0.9),
                        new SemanticCandidateItem(wantedChunk, 0.9)));

        assertEquals(1, receipt.booked(), "the in-scope pair still books");
        assertEquals(1, receipt.rejected(), "the chunk of another document is refused at the door");
        Integer stray = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE chunk_id = ?",
                Integer.class, foreignChunk);
        assertEquals(0, stray, "no row may point at a chunk outside the named target");
    }

    @Test
    void refusedCrossDocumentPairReEntersWithTieredStatus() throws Exception {
        long projectId = newProject();
        Object[] source = harvestDocument(projectId);
        @SuppressWarnings("unchecked")
        List<Long> sourceAssets = (List<Long>) source[1];
        Object[] target = harvestDocument(projectId);
        long targetDoc = (long) target[0];
        long chunkId = insertChunk(targetDoc, "ReenterFlow", 1);

        linkService.bookCrossDocumentCandidates(sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.5)));
        long linkId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_document_image_link WHERE image_id = ? AND chunk_id = ?",
                Long.class, sourceAssets.get(0), chunkId);
        linkService.reject(targetDoc, linkId);

        SemanticBookingReceipt again = linkService.bookCrossDocumentCandidates(
                sourceAssets.get(0), targetDoc,
                List.of(new SemanticCandidateItem(chunkId, 0.9)));

        assertEquals(1, again.booked(), "a refused pair may re-enter on stronger evidence");
        assertEquals("linked", semanticRow(sourceAssets.get(0), chunkId).get("status"),
                "the stronger score lands in its own tier instead of the old queue row");
    }
}
