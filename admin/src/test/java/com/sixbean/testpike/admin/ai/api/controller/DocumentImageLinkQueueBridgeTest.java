package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkOcrTextView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkQueueRowView;
import com.sixbean.testpike.admin.ai.api.dto.ImageLinkQueueView;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Picture-text confirmation queue bridge doors (admin side, L2 with the remote
 * client faked at the integration boundary):
 * 1) GET /{id}/image-links/queue passes the page shape through verbatim and
 *    gates on the document's owning project (fetch doc first, then assertCanView);
 * 2) the confirm/reject doors use the requirement-write guard and forward the
 *    exact (documentId, linkId) pair — the ownership cross-check itself lives in
 *    the core ledger, the bridge never re-implements it;
 * 3) core's honest refusal for a foreign or already-decided row propagates
 *    verbatim instead of being swallowed into a fake success.
 * The real admin-core-DB chain is covered by the batch-close L3 window.
 */
class DocumentImageLinkQueueBridgeTest {

    private final StreamDoorTestAssembly wiring = new StreamDoorTestAssembly();

    @AfterEach
    void tearDown() {
        LoggedUserFixture.logout();
    }

    private static DocumentInfoView docFixture(long docId, long projectId) {
        return new DocumentInfoView(docId, projectId, "PRD-proto.docx", "docx",
                "hash", 4096L, "k", 4, 12, null, null, true, true, true, 0, null, null, null,
                null /* setId: document lives on its own */);
    }

    private static ImageLinkQueueView queueFixture() {
        return new ImageLinkQueueView(List.of(
                new ImageLinkQueueRowView(31L, 7L, 12L, "login-page.png",
                        "页面: 登录页 | 导航: 顶部菜单 | 字段: 账号/密码", "3.1 登录", // no-cjk-keep: extracted chinese PRD text is the payload under passthrough test (business content data)
                        "semantic", 0.82, "pending_confirm", LocalDateTime.of(2026, 11, 27, 9, 30), null,
                        1, 12),
                new ImageLinkQueueRowView(32L, 8L, 15L, "order-page.png",
                        "页面: 订单列表 | 操作: 导出", "4.2 订单", // no-cjk-keep: extracted chinese PRD text is the payload under passthrough test (business content data)
                        "anchor", 1.0, "pending_confirm", LocalDateTime.of(2026, 11, 27, 9, 31), null,
                        null, null)),
                2L, 1, 20);
    }

    @Test
    void queueRead_passesPagingAndStatusFilterVerbatim_afterFetchingDocThenVisibility() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        when(wiring.coreDocumentClient.imageLinkQueue(12L, "pending_confirm", 1, 20))
                .thenReturn(queueFixture());

        Response<ImageLinkQueueView> resp =
                wiring.documentController.imageLinkQueue(12L, "pending_confirm", 1, 20);

        assertEquals("0", resp.getCode());
        assertEquals(2L, resp.getData().total(), "the real row total must arrive intact so the footer count cannot drift");
        assertEquals(2, resp.getData().items().size());
        ImageLinkQueueRowView row = resp.getData().items().get(0);
        assertEquals(31L, row.linkId());
        assertEquals(0.82, row.confidence(), 1e-9, "the surfaced match-confidence field must not be silently dropped");
        assertEquals("semantic", row.channel());
        assertEquals("pending_confirm", row.status());
        assertEquals(1, row.ocrStatus().intValue(),
                "the row must carry the OCR archive state so the window can offer the text tab");
        assertEquals(12, row.ocrTextChars().intValue(),
                "the row must carry the archived character count without inlining the full text");
        assertNull(resp.getData().items().get(1).ocrStatus(),
                "a row whose text layer was never archived must stay null instead of a fake zero state");
        verify(wiring.guard).assertCanView(any(CurrentUser.class), eq(42L));
    }

    @Test
    void confirmDoor_usesRequirementWriteGuard_andForwardsExactDocumentRowPair() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));

        Response<Void> resp = wiring.documentController.confirmImageLink(12L, 31L);

        assertEquals("0", resp.getCode());
        verify(wiring.guard).assertCanWriteRequirement(any(CurrentUser.class), eq(42L));
        verify(wiring.coreDocumentClient).confirmImageLink(12L, 31L);
    }

    @Test
    void rejectDoor_sharesConfirmGuard_andForwardsSameDocumentRowPair() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));

        Response<Void> resp = wiring.documentController.rejectImageLink(12L, 32L);

        assertEquals("0", resp.getCode());
        verify(wiring.guard).assertCanWriteRequirement(any(CurrentUser.class), eq(42L));
        verify(wiring.coreDocumentClient).rejectImageLink(12L, 32L);
    }

    @Test
    void foreignOrDecidedRow_surfacesCoreRefusalVerbatim_bridgeNeverFakesSuccess() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        doThrow(new ServiceException("this candidate pairing is not part of the document or was already confirmed", 409))
                .when(wiring.coreDocumentClient).confirmImageLink(12L, 999L);

        ServiceException err = assertThrows(ServiceException.class,
                () -> wiring.documentController.confirmImageLink(12L, 999L));
        assertEquals(409, err.getCode());
    }

    @Test
    void rowViewDoorUsesTheQueueViewGuard_andForwardsTheExactRowPair() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        when(wiring.coreDocumentClient.imageLinkViewUrl(12L, 31L))
                .thenReturn("http://storage.local/proto-page.png?signature");

        Response<String> resp = wiring.documentController.imageLinkViewUrl(12L, 31L);

        assertEquals("0", resp.getCode());
        assertEquals("http://storage.local/proto-page.png?signature", resp.getData(),
                "the signed picture url must arrive intact so the viewer can load the very picture");
        verify(wiring.guard).assertCanView(any(CurrentUser.class), eq(42L));
        verify(wiring.guard, never()).assertCanWriteRequirement(any(CurrentUser.class), anyLong());
        verify(wiring.coreDocumentClient).imageLinkViewUrl(12L, 31L);
    }

    @Test
    void supplementDoor_UsesRequirementWriteGuard_andForwardsTheText() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        when(wiring.coreDocumentClient.saveImageLinkSupplement(12L, 31L, "图里第 3 步按钮文案为“提交并关闭”")) // no-cjk-keep: reviewer-written business text is the payload under passthrough test
                .thenReturn("图里第 3 步按钮文案为“提交并关闭”"); // no-cjk-keep: reviewer-written business text is the payload under passthrough test

        Response<String> resp = wiring.documentController.saveImageLinkSupplement(12L, 31L,
                new com.sixbean.testpike.admin.ai.api.dto.ImageLinkSupplementRequest("图里第 3 步按钮文案为“提交并关闭”")); // no-cjk-keep: reviewer-written business text is the payload under passthrough test

        assertEquals("0", resp.getCode());
        assertEquals("图里第 3 步按钮文案为“提交并关闭”", resp.getData(), // no-cjk-keep: reviewer-written business text is the payload under passthrough test
                "the saved supplement must come back verbatim so the window shows what was stored");
        verify(wiring.guard).assertCanWriteRequirement(any(CurrentUser.class), eq(42L));
        verify(wiring.coreDocumentClient).saveImageLinkSupplement(12L, 31L, "图里第 3 步按钮文案为“提交并关闭”"); // no-cjk-keep: reviewer-written business text is the payload under passthrough test
    }

    @Test
    void insufficientVisibilityQueueRead_isRejectedBeforeTouchingCoreLedger() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        doThrow(new ServiceException("not allowed to view this project", 403))
                .when(wiring.guard).assertCanView(any(CurrentUser.class), eq(42L));

        assertThrows(ServiceException.class,
                () -> wiring.documentController.imageLinkQueue(12L, null, 1, 20));
        verify(wiring.coreDocumentClient, never()).imageLinkQueue(any(Long.class).longValue(),
                any(), any(Integer.class).intValue(), any(Integer.class).intValue());
    }

    @Test
    void rerunDoor_usesRequirementWriteGuard_andReturnsTheRunReceiptVerbatim() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        when(wiring.coreDocumentClient.rerunImageLinkTranscription(12L, 31L))
                .thenReturn(new com.sixbean.testpike.admin.ai.api.dto.ImageAssetRerunReceiptView(
                        77L, "run-token-9", "pending"));

        Response<com.sixbean.testpike.admin.ai.api.dto.ImageAssetRerunReceiptView> resp =
                wiring.documentController.retranscribeImageLink(12L, 31L);

        assertEquals("0", resp.getCode());
        assertEquals(77L, resp.getData().imageAssetId(),
                "the receipt must name the picture that started again");
        assertEquals("run-token-9", resp.getData().parseToken(),
                "the run token must reach the row so it can follow this very attempt");
        assertEquals("pending", resp.getData().status());
        verify(wiring.guard).assertCanWriteRequirement(any(CurrentUser.class), eq(42L));
        verify(wiring.coreDocumentClient).rerunImageLinkTranscription(12L, 31L);
    }

    @Test
    void ocrTextDoor_passesArchivedTextVerbatim_underTheQueueViewGuard() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        when(wiring.coreDocumentClient.imageLinkOcrText(12L, 31L))
                .thenReturn(new ImageLinkOcrTextView(1, "native-ocr-worker",
                        LocalDateTime.of(2026, 12, 3, 18, 40),
                        "订单页 | 提交 | 数量 3", 12, null, // no-cjk-keep: archived OCR payload is the business content under passthrough test
                        List.of("数量 3"), null)); // no-cjk-keep: gap word under passthrough test

        Response<ImageLinkOcrTextView> resp = wiring.documentController.imageLinkOcrText(12L, 31L);

        assertEquals("0", resp.getCode());
        assertEquals(1, resp.getData().status());
        assertEquals("native-ocr-worker", resp.getData().engine());
        assertEquals("订单页 | 提交 | 数量 3", resp.getData().text(), // no-cjk-keep: archived OCR payload is the business content under passthrough test
                "the archived text must arrive verbatim so the text tab shows what the engine actually read");
        assertEquals(12, resp.getData().textChars());
        assertEquals(List.of("数量 3"), resp.getData().missingKeywords(), // no-cjk-keep: gap word under passthrough test
                "the words the summary never wrote must reach the comparison window unchanged");
        verify(wiring.guard).assertCanView(any(CurrentUser.class), eq(42L));
        verify(wiring.guard, never()).assertCanWriteRequirement(any(CurrentUser.class), anyLong());
        verify(wiring.coreDocumentClient).imageLinkOcrText(12L, 31L);
    }

    @Test
    void unarchivedRowTextDoor_surfacesCoreRefusalWithItsNamedSwitch_bridgeNeverFakesEmptyText() {
        LoggedUserFixture.loginAsTestLead(7L);
        when(wiring.coreDocumentClient.get(12L)).thenReturn(docFixture(12L, 42L));
        doThrow(new ServiceException("the OCR text of this picture was never archived; enable "
                + "ai.doc.image.ocr-archive and re-parse the requirement document", 409))
                .when(wiring.coreDocumentClient).imageLinkOcrText(12L, 31L);

        ServiceException err = assertThrows(ServiceException.class,
                () -> wiring.documentController.imageLinkOcrText(12L, 31L));

        assertEquals(409, err.getCode());
        org.junit.jupiter.api.Assertions.assertTrue(err.getMessage().contains("ai.doc.image.ocr-archive"),
                "the refusal must name the switch the reviewer has to turn on");
    }
}
