package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt;
import com.sixbean.testpike.core.document.api.dto.SemanticCandidateItem;
import com.sixbean.testpike.core.document.api.dto.SemanticMatchTarget;
import com.sixbean.testpike.core.document.domain.component.DocumentImageMatchScanner;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxImageFixture;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Picture-text matching ledger doors (anchor direct-link, semantic queue,
 * confidence floor). Real dev database on this chain slot, no mocks; cleanup
 * deletes only rows created here. Three red anchors from the ruling doc:
 * a structurally anchored picture books a linked row without any human step,
 * a semantic candidate above the floor waits in the queue and needs one click
 * to take effect, a candidate below the floor never reaches the ledger at all.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentImageLinkLedgerTest {

    private static final String FLOOR_KEY = "doc.image.match.queue-floor";
    private static final String RESCAN_CAP_KEY = "doc.image.rescan-attempt-cap";

    @Autowired
    private com.sixbean.testpike.core.support.DocumentImageLedgerRig rig;
    @Autowired
    private DocumentImageMatchScanner matchScanner;

    private DocumentImageLinkService linkService;
    private DocumentService documentService;
    private ProjectService projectService;
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    private com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder configCache;

    private Long createdProjectId;

    @org.junit.jupiter.api.BeforeEach
    void bindRigDoors() {
        this.linkService = rig.linkService();
        this.documentService = rig.documentService();
        this.projectService = rig.projectService();
        this.jdbcTemplate = rig.jdbc();
        this.configCache = rig.configCache();
    }

    /** Uploads a two-picture .docx and returns (documentId, assetIds). */
    private Object[] harvest() throws Exception {
        createdProjectId = rig.createScratchProject(UUID.randomUUID().toString().substring(0, 8));
        return rig.harvestDocument(createdProjectId);
    }

    private long insertChunk(long documentId, String chapter, int seq) {
        // the upload parse leg already wrote chunks; this fixture replaces one
        // sequence slot with a known chapter — rows belong to this test only
        return com.sixbean.testpike.core.support.ChapterSlotFixture
                .replaceSlot(jdbcTemplate, documentId, chapter, seq);
    }

    private void markDone(long assetId, String anchorHeading) {
        rig.markDone(assetId, anchorHeading);
    }

    private Map<String, Object> linkRow(long imageId) {
        return jdbcTemplate.queryForMap(
                "SELECT channel, status, confidence FROM tp_document_image_link"
                        + " WHERE image_id = ?", imageId);
    }

    @AfterEach
    void tearDown() {
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
        rig.setConfig(FLOOR_KEY, "0.35");
    }

    @Test
    void digestReadSideServesOnlyEffectiveCardsWithSummary() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        long anchored = assetIds.get(0);
        long pendingThenLinked = assetIds.get(1);
        markDone(anchored, "CheckoutFlow");
        long chunkId = insertChunk(documentId, "CheckoutFlow", 1);
        linkService.linkAnchoredForDocument(documentId);

        // an unconfirmed semantic candidate of the very same chunk must stay
        // out of the extraction context (low-confidence hard-booking is the
        // red line this read side re-guards)
        long queueRow = linkService.bookSemanticCandidate(pendingThenLinked, chunkId, 0.9);
        List<com.sixbean.testpike.core.document.api.dto.LinkedImageView> views =
                linkService.linkedDigestsByChunk(documentId, 3);
        assertEquals(1, views.size(), "only the effective anchor row is served");
        assertEquals(anchored, views.get(0).imageId());
        assertEquals(chunkId, views.get(0).chunkId());

        // after the human click takes effect the card joins (once its own
        // transcription has landed), ranked by confidence
        markDone(pendingThenLinked, "PayFlow");
        linkService.confirm(documentId, queueRow);
        views = linkService.linkedDigestsByChunk(documentId, 3);
        assertEquals(2, views.size(), "confirmed semantic row now serves too");
        assertEquals(anchored, views.get(0).imageId(), "confidence 1.0 anchor ranks first");

        // a linked asset whose transcription never landed has no body to fuse:
        // the read side drops it so no bare anchor crowds the block
        jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status='running',"
                + " transcript_summary=NULL WHERE id = ?", pendingThenLinked);
        views = linkService.linkedDigestsByChunk(documentId, 3);
        assertEquals(1, views.size(), "summary-less assets are excluded");

        // per-chunk ceiling: topK=1 keeps only the highest rank
        jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status='done',"
                + " transcript_summary='## page: pay' WHERE id = ?", pendingThenLinked);
        views = linkService.linkedDigestsByChunk(documentId, 1);
        assertEquals(1, views.size(), "topK bounds the per-chunk cards");
        assertEquals(anchored, views.get(0).imageId());
    }

    @Test
    void anchoredPictureBooksLinkedRowWithoutHumanStep() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        long assetId = assetIds.get(0);
        markDone(assetId, "CheckoutFlow");
        insertChunk(documentId, "CheckoutFlow", 1);

        int booked = linkService.linkAnchoredForDocument(documentId);

        assertTrue(booked >= 1, "the anchored picture must book a direct link");
        Map<String, Object> row = linkRow(assetId);
        assertEquals("anchor", row.get("channel"));
        assertEquals("linked", row.get("status"));
        assertEquals(1.0, ((Number) row.get("confidence")).doubleValue(), 1e-9);

        assertEquals(0, linkService.linkAnchoredForDocument(documentId),
                "re-running the anchor leg is a no-op for already-linked assets");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, assetId).intValue());
    }

    @Test
    void scannerPicksUpDoneAssetsWithoutAnchorLink() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null); // no structural evidence: must not book
        insertChunk(documentId, "AnyChapter", 1);

        matchScanner.sweepOnce();

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, assetIds.get(0)).intValue(),
                "a done asset without an anchor heading must not be auto-linked");

        markDone(assetIds.get(0), "AnyChapter");
        int docs = matchScanner.sweepOnce();
        assertTrue(docs >= 1, "the sweep must cover documents with unlinked done assets");
        assertEquals("linked", linkRow(assetIds.get(0)).get("status"));
    }

    @Test
    void batchDoorCountsQueuedBelowFloorAndForeignPairsWithoutAborting() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long ownChunk = insertChunk(documentId, "QueueCounting", 1);

        SemanticBookingReceipt receipt = linkService.bookSemanticCandidates(documentId,
                assetIds.get(0), List.of(
                        new SemanticCandidateItem(ownChunk, 0.91),
                        new SemanticCandidateItem(ownChunk, 0.12),
                        new SemanticCandidateItem(null, 0.80),
                        new SemanticCandidateItem(999999999L, 0.80)));

        assertEquals(1, receipt.booked(), "only the above-floor own-chunk pair queues");
        assertEquals(1, receipt.belowFloor(), "the below-floor candidate is counted, not booked");
        assertEquals(2, receipt.rejected(),
                "the malformed pair and the foreign chunk are both counted "
                        + "and neither aborts the batch");
        assertEquals(0, receipt.alreadyBooked());
        assertEquals("pending_confirm", linkRow(assetIds.get(0)).get("status"));

        SemanticBookingReceipt replay = linkService.bookSemanticCandidates(documentId,
                assetIds.get(0), List.of(new SemanticCandidateItem(ownChunk, 0.91)));
        assertEquals(0, replay.booked(), "re-running the batch books nothing twice");
        assertEquals(1, replay.alreadyBooked(), "the replay reports the row already waiting");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, assetIds.get(0)).intValue());
    }

    @Test
    void batchDoorRefusesForeignAssetNamingOwningDocument() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "ForeignGuard", 1);

        ServiceException guard = assertThrows(ServiceException.class,
                () -> linkService.bookSemanticCandidates(documentId + 999999L, assetIds.get(0),
                        List.of(new SemanticCandidateItem(chunkId, 0.9))));
        assertEquals(BizErrorCode.VALIDATION_ERROR, guard.getCode());
        assertTrue(guard.getMessage().contains(String.valueOf(assetIds.get(0))),
                "the refusal names the asset id");
        assertTrue(guard.getMessage().contains("图文确认队列"),
                "the refusal points at the confirmation queue page");
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, assetIds.get(0)).intValue(),
                "a refusal writes no ledger row");
    }

    @Test
    void pendingTargetsListReportsOnlySummarisedAssetsStillWithoutCandidates() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "TargetsRead", 1);

        List<SemanticMatchTarget> before = linkService.pendingSemanticTargets(documentId, 20);
        assertTrue(before.stream().anyMatch(t -> t.imageId() == assetIds.get(0)),
                "a summarised picture without candidates is offered to the matching leg");
        assertTrue(before.stream().allMatch(t -> t.summary() != null && !t.summary().isBlank()),
                "an empty summary never reaches the matching leg");

        linkService.bookSemanticCandidates(documentId, assetIds.get(0),
                List.of(new SemanticCandidateItem(chunkId, 0.9)));

        List<SemanticMatchTarget> after = linkService.pendingSemanticTargets(documentId, 20);
        assertTrue(after.stream().noneMatch(t -> t.imageId() == assetIds.get(0)),
                "once candidates exist the picture leaves the pending list (replay-safe leg)");
        assertEquals(0, linkService.pendingSemanticTargets(documentId, 0).size(),
                "a non-positive cap returns no targets");
    }

    @Test
    void semanticCandidateAboveFloorWaitsInQueueAndNeedsOneClick() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);

        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.82);
        assertTrue(linkId > 0, "a candidate above the floor books a queue row");
        Map<String, Object> row = linkRow(assetIds.get(0));
        assertEquals("semantic", row.get("channel"));
        assertEquals("pending_confirm", row.get("status"),
                "semantic matches never take effect without the human click");

        linkService.confirm(documentId, linkId);
        assertEquals("linked", linkRow(assetIds.get(0)).get("status"));

        ServiceException guard = assertThrows(ServiceException.class,
                () -> linkService.confirm(documentId, linkId));
        assertEquals(BizErrorCode.VALIDATION_ERROR, guard.getCode());
        assertTrue(guard.getMessage().contains("已挂接"),
                "the refusal must name the current state in the words the queue screen shows");
        assertTrue(guard.getMessage().contains(String.valueOf(linkId)),
                "the refusal must name the row id so the operator knows which pair stayed untouched");
        assertTrue(guard.getMessage().contains("文档管理"),
                "the refusal must name the recovery path as a literal menu entry");
    }

    @Test
    void rowViewDoorSignsTheClickedPictureAndRefusesForeignRows() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);
        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.82);

        String url = linkService.viewUrlForLink(documentId, linkId);
        assertTrue(url != null && url.startsWith("http"),
                "the clicked picture name answers a signed read of the stored bytes, never an empty url");

        ServiceException foreign = assertThrows(ServiceException.class,
                () -> linkService.viewUrlForLink(documentId + 1, linkId));
        assertEquals(BizErrorCode.VALIDATION_ERROR, foreign.getCode());
        assertTrue(foreign.getMessage().contains(String.valueOf(linkId)),
                "a row of another document is refused naming the row id");

        ServiceException ghost = assertThrows(ServiceException.class,
                () -> linkService.viewUrlForLink(documentId, linkId + 999_999));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ghost.getCode());
        assertTrue(ghost.getMessage().contains("图文确认队列"), // no-cjk-keep: refusal wording is the assertion subject (queue label the operator reads)
                "a purged row names the queue entry the operator can reopen");
    }

    @Test
    void reviewerSupplementLandsOnTheAssetAndReachesTheDigest() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);
        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.82);
        linkService.confirm(documentId, linkId);

        String text = "Figure 3 button label: Submit and close";
        assertEquals(text, linkService.saveSummarySupplement(documentId, linkId, "   " + text + "  ", 1L),
                "the supplement is stored trimmed and echoed back verbatim");

        var page = linkService.queuePage(documentId, "linked", 1, 20);
        assertEquals(text, page.items().get(0).supplement(),
                "the queue row carries the supplement so the reviewer sees what was stored");

        var digests = linkService.linkedDigestsByChunk(documentId, 3);
        assertTrue(digests.get(0).summary().contains("人工补充"), // no-cjk-keep: prompt-facing section label is the assertion subject
                "downstream generation receives the composed summary (model card + supplement)");
        assertTrue(digests.get(0).summary().contains(text));
        assertTrue(digests.get(0).summary().contains("page: checkout"),
                "the model card itself stays in place — the supplement never replaces it");

        assertTrue(linkService.saveSummarySupplement(documentId, linkId, "   ", 1L) == null,
                "a blank text clears the supplement");
        assertTrue(!linkService.linkedDigestsByChunk(documentId, 3).get(0).summary().contains("人工补充"), // no-cjk-keep: prompt-facing section label is the assertion subject
                "a cleared supplement leaves the digest back at the model card alone");

        assertThrows(ServiceException.class,
                () -> linkService.saveSummarySupplement(documentId + 1, linkId, text, 1L),
                "a row of another document is refused");
    }

    @Test
    void rejectedCandidateCanRefuseAndIsNotReApplied() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);
        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.6);

        linkService.reject(documentId, linkId);

        assertEquals("rejected", linkRow(assetIds.get(0)).get("status"));
        assertThrows(ServiceException.class, () -> linkService.confirm(documentId, linkId),
                "a refused row never flips to linked through the confirm door");
    }

    @Test
    void lowConfidenceCandidateNeverReachesLedgerAndFloorIsHot() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);

        long skipped = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.10);

        assertEquals(-1, skipped, "below-floor candidates are refused at the door");
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE image_id = ?",
                Integer.class, assetIds.get(0)).intValue(),
                "the floor keeps silent wrong pictures out of the ledger");

        rig.setConfig(FLOOR_KEY, "0.05"); // the service reads the in-process config cache
        long booked = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.10);
        assertTrue(booked > 0, "the floor is read fresh on every call (hot update)");
    }

    @Test
    void crossDocumentPairIsRefusedNamingTheInput() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        String code2 = UUID.randomUUID().toString().substring(0, 8);
        long otherProject = projectService.create(1L,
                new ProjectCreateInput("piclink2-" + code2, code2, "zh-CN", "P1", null));
        DocumentInfo other = documentService.upload(1L, otherProject,
                "proto-spec-other-" + code2 + ".docx",
                DocxImageFixture.singlePicture(
                        DocxImageFixture.png(16, 16, 0x101010), "one.png"), null);
        long foreignChunk = insertChunk(other.id(), "Other", 1);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> linkService.bookSemanticCandidate(assetIds.get(0), foreignChunk, 0.9));
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains(String.valueOf(assetIds.get(0)))
                        && refusal.getMessage().contains(String.valueOf(foreignChunk)),
                "the refusal must name both offending ids");
        jdbcTemplate.update("DELETE FROM tp_document_chunk WHERE document_id = ?", other.id());
        jdbcTemplate.update("DELETE FROM tp_document WHERE project_id = ?", otherProject);
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", otherProject);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", otherProject);
    }

    @Test
    void queuePageServesPendingPairsHighConfidenceFirstWithBothSidesInline() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkA = insertChunk(documentId, "PayConfirm", 1);
        long chunkB = insertChunk(documentId, "LoginFlow", 2);
        long topLinkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkA, 0.91);
        linkService.bookSemanticCandidate(assetIds.get(0), chunkB, 0.55);

        var first = linkService.queuePage(documentId, null, 1, 1);
        assertEquals(2, first.total(), "the queue reports the full pending count");
        assertEquals(1, first.items().size(), "one page serves exactly the requested size");
        var top = first.items().get(0);
        assertEquals(0.91, top.confidence(), 1e-9, "highest confidence answers first");
        assertEquals("PayConfirm", top.chapter(), "the text side is inline in the row");
        assertEquals("pending_confirm", top.status());
        assertEquals(topLinkId, top.linkId());
        assertTrue(top.fileName() != null && !top.fileName().isBlank(),
                "the picture side carries its file name for the reviewer");
        assertTrue(top.summary() != null && top.summary().contains("page"),
                "the picture side carries the structured summary excerpt");

        var second = linkService.queuePage(documentId, null, 2, 1);
        assertEquals(2, second.total());
        assertEquals(0.55, second.items().get(0).confidence(), 1e-9);
        assertEquals(0, linkService.queuePage(documentId + 991757, null, 1, 20).total(),
                "a foreign document id never sees these rows");

        linkService.confirm(documentId, top.linkId());
        assertEquals(1, linkService.queuePage(documentId, "pending_confirm", 1, 20).total(),
                "one click moves the decided row out of the pending queue");
        assertEquals(1, linkService.queuePage(documentId, "linked", 1, 20).total(),
                "the decided row shows up under the linked filter");
    }

    @Test
    void queueRowCarriesOcrArchiveStateAndTextDoorServesTheArchivedLayer() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayConfirm", 1);
        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.82);

        var unarchived = linkService.queuePage(documentId, null, 1, 20).items().get(0);
        assertTrue(unarchived.ocrStatus() == null,
                "a picture without an archived layer must not pretend a state");
        ServiceException missing = assertThrows(ServiceException.class,
                () -> linkService.ocrTextForLink(documentId, linkId));
        assertEquals(BizErrorCode.NOT_FOUND, missing.getCode());
        assertTrue(missing.getMessage().contains("ai.doc.image.ocr-archive"),
                "the refusal must name the switch that turns archiving on");
        assertTrue(missing.getMessage().contains("需求文档"), // no-cjk-keep: menu name literal from the product is the asserted pointer text
                "the refusal must name the recovery entry as a literal menu name");

        jdbcTemplate.update("UPDATE tp_document_image SET ocr_text = ?, ocr_engine = ?,"
                        + " ocr_status = 1, ocr_at = now() WHERE id = ?",
                "登录页\n账号 密码\n登录", "tess-cpu", assetIds.get(0)); // no-cjk-keep: extraction payload under test is Chinese picture text

        var archived = linkService.queuePage(documentId, null, 1, 20).items().get(0);
        assertEquals(1, archived.ocrStatus().intValue());
        assertEquals(12, archived.ocrTextChars().intValue(),
                "the list row only carries the character count, not the full text");

        var text = linkService.ocrTextForLink(documentId, linkId);
        assertEquals(1, text.status());
        assertEquals("tess-cpu", text.engine());
        assertEquals("登录页\n账号 密码\n登录", text.text()); // no-cjk-keep: extraction payload under test is Chinese picture text
        assertEquals(12, text.textChars());
        assertTrue(text.archivedAt() != null, "the archived time travels with the text");

        ServiceException foreign = assertThrows(ServiceException.class,
                () -> linkService.ocrTextForLink(documentId + 991757, linkId));
        assertEquals(BizErrorCode.VALIDATION_ERROR, foreign.getCode());

        jdbcTemplate.update("UPDATE tp_document_image SET ocr_text = NULL, ocr_status = 3,"
                + " ocr_error = ? WHERE id = ?", "engine timeout", assetIds.get(0));
        var failed = linkService.ocrTextForLink(documentId, linkId);
        assertEquals(3, failed.status(),
                "an archived engine failure is returned as an honest state, not an exception");
        assertEquals("engine timeout", failed.error());
        assertEquals(0, failed.textChars());
        assertTrue(failed.text() == null, "a failed read never fabricates text");
    }

    @Test
    void ocrTextDoorListsWordsTheSummaryNeverWrote() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        long chunkId = insertChunk(documentId, "PayGap", 1);
        long linkId = linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.82);

        jdbcTemplate.update("UPDATE tp_document_image SET ocr_text = ?, ocr_status = 1, ocr_at = now(),"
                        + " transcript_summary = ? WHERE id = ?",
                "登录页\n账号 密码 验证码", "登录页", assetIds.get(0)); // no-cjk-keep: fixture text under test is Chinese picture content

        var view = linkService.ocrTextForLink(documentId, linkId);
        assertEquals(List.of("账号", "密码", "验证码"), view.missingKeywords(), // no-cjk-keep: fixture text under test is Chinese picture content
                "the door lists every picture word the summary never wrote");
        org.junit.jupiter.api.Assertions.assertNull(view.missingReason());
        assertFalse(view.missingKeywords().contains("登录页"), // no-cjk-keep: fixture text under test is Chinese picture content
                "a word the summary already wrote is never reported as missing");

        jdbcTemplate.update("UPDATE tp_document_image SET ocr_text = NULL, ocr_status = 2 WHERE id = ?",
                assetIds.get(0));
        var blank = linkService.ocrTextForLink(documentId, linkId);
        assertEquals(0, blank.missingKeywords().size(),
                "no archived text means no list");
        assertEquals("no-ocr-text", blank.missingReason(),
                "the empty list carries a named reason instead of pretending full coverage");
    }

    @Test
    void queuePageRefusesUnknownStatusNamingTheValue() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> linkService.queuePage(documentId, "half_linked", 1, 20),
                "an invented status filter is refused at the door, not served empty");
        assertTrue(refusal.getMessage().contains("half_linked"),
                "the refusal names the offending filter value");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertEquals(0, linkService.queuePage(documentId, "pending_confirm", 1, 20).total(),
                "a document with no booked pairs serves an honest zero, not an error");
    }

    @Test
    void rescanCandidatesSurfaceDocumentsAwaitingTheSemanticLeg() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];

        // nothing transcribed: the document owns no matchable picture yet
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .noneMatch(row -> row.documentId() == documentId),
                "a document without transcribed summaries is not a rescan candidate");

        markDone(assetIds.get(0), "CheckoutFlow");
        long chunkId = insertChunk(documentId, "CheckoutFlow", 1);
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .anyMatch(row -> row.documentId() == documentId),
                "a transcribed summary with no semantic row is rescan work");

        // once the transcribed picture owns a semantic candidate row the
        // document leaves the queue: the sweep is a retry, not a re-scan
        linkService.bookSemanticCandidate(assetIds.get(0), chunkId, 0.9);
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .noneMatch(row -> row.documentId() == documentId),
                "a fully booked document is not swept again");

        // a non-positive cap reads as an honest zero, never a whole-ledger scan
        assertEquals(0, linkService.listRescanCandidateDocs(0).size());
    }

    @Test
    void rescanAttemptCapDropsExhaustedPicturesFromBothDoors() throws Exception {
        Object[] ctx = harvest();
        long documentId = (long) ctx[0];
        @SuppressWarnings("unchecked")
        List<Long> assetIds = (List<Long>) ctx[1];
        markDone(assetIds.get(0), null);
        markDone(assetIds.get(1), null);
        insertChunk(documentId, "CheckoutFlow", 1);
        rig.setConfig(RESCAN_CAP_KEY, "2");

        // one recorded sweep attempt walks the counter through the reporting door
        linkService.recordRescanAttempts(List.of(assetIds.get(0)));
        assertEquals(1, attemptsOf(assetIds.get(0)));

        // below the cap the picture is still sweep work on both read doors
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .anyMatch(row -> row.documentId() == documentId));
        assertTrue(linkService.pendingSemanticTargets(documentId, 10).stream()
                .anyMatch(target -> target.imageId() == assetIds.get(0)));

        // at the cap it leaves both doors: a permanently refused picture must
        // stop burning one embedding every sweep tick (the chronic-cost leak)
        linkService.recordRescanAttempts(List.of(assetIds.get(0)));
        assertEquals(2, attemptsOf(assetIds.get(0)));
        assertTrue(linkService.pendingSemanticTargets(documentId, 10).stream()
                .noneMatch(target -> target.imageId() == assetIds.get(0)),
                "an exhausted picture is not served as a pending target");
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .anyMatch(row -> row.documentId() == documentId),
                "the sibling pending picture keeps its document swept");

        // a pending-wide retry (the failed-document path) walks every still
        // pending picture at once, and once all are exhausted the document
        // leaves the candidate enumeration
        linkService.recordRescanAttemptsForPending(documentId);
        linkService.recordRescanAttemptsForPending(documentId);
        assertEquals(2, attemptsOf(assetIds.get(1)));
        assertFalse(linkService.listRescanCandidateDocs(500).stream()
                .anyMatch(row -> row.documentId() == documentId),
                "a fully exhausted document drops out of the sweep");

        // the cap is a hot key: raising it returns the pictures without any redeploy
        rig.setConfig(RESCAN_CAP_KEY, "9");
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .anyMatch(row -> row.documentId() == documentId),
                "a raised cap re-admits exhausted pictures immediately");
    }

    private int attemptsOf(long imageAssetId) {
        Integer stored = jdbcTemplate.queryForObject(
                "SELECT rescan_attempts FROM tp_document_image WHERE id = ?",
                Integer.class, imageAssetId);
        return stored == null ? -1 : stored;
    }

    @Test
    void rescanCandidatesIncludeStandalonePictureDocWhenProjectHasTextSources() throws Exception {
        // Cross-document channel driver: a picture uploaded as its own
        // document has no chapters, so the old own-chunks EXISTS excluded it
        // from every sweep and its summary never met the matcher. It becomes
        // rescan work as soon as the project owns any chaptered document to
        // match against; in a textless project it must stay out (nothing to
        // link — sweeping it would burn retrieval for a guaranteed zero).
        createdProjectId = rig.createScratchProject(
                UUID.randomUUID().toString().substring(0, 8));
        long pictureDoc = insertStandalonePictureDoc(createdProjectId);
        assertTrue(linkService.listRescanCandidateDocs(500).stream()
                .noneMatch(row -> row.documentId() == pictureDoc),
                "a picture doc in a textless project is not swept");

        long textDoc = insertPlainDoc(createdProjectId, "sibling spec");
        jdbcTemplate.update("INSERT INTO tp_document_chunk"
                + " (document_id, chapter, seq, content) VALUES (?, ?, 0, ?)",
                textDoc, "CheckoutFlow", "checkout flow steps");

        var hit = linkService.listRescanCandidateDocs(500).stream()
                .filter(row -> row.documentId() == pictureDoc).findFirst();
        assertTrue(hit.isPresent(),
                "the sibling chaptered document opens the cross-document sweep");
        assertEquals(createdProjectId, hit.get().projectId());
    }

    /** Minimal picture-only document: one done asset, zero chunks. */
    private long insertStandalonePictureDoc(long projectId) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Long doc = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash,"
                        + " size_bytes, status, created_by)"
                        + " VALUES (?, ?, 'png', ?, 2048, 1, 1) RETURNING id",
                Long.class, projectId, "proto-" + token.substring(0, 8) + ".png", token);
        jdbcTemplate.update("INSERT INTO tp_document_image (document_id, file_name,"
                + " media_type, sha256, byte_size, transcribe_status, transcript_summary)"
                + " VALUES (?, ?, 'image/png', ?, 2048, 'done', '## page: standalone proto')",
                doc, "proto-" + token.substring(0, 8) + ".png", token + token);
        return doc;
    }

    private long insertPlainDoc(long projectId, String name) {
        String token = UUID.randomUUID().toString().replace("-", "");
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash,"
                        + " size_bytes, status, created_by)"
                        + " VALUES (?, ?, 'md', ?, 4096, 0, 1) RETURNING id",
                Long.class, projectId, name + "-" + token.substring(0, 8), token);
    }
}
