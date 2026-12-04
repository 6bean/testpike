package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comment attachment door accepts images plus stored-verbatim documents
 * (pdf/docx/xlsx) with container-level byte sniffing from the catalog
 * single source; legacy OLE2 and disguised payloads stay refused, and the
 * chat image door keeps refusing document bytes entirely.
 */
class UploadAttachmentDocumentDoorTest {

    private static final byte[] PNG = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1};
    private static final byte[] PDF = "%PDF-1.7\n%d".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP = new byte[]{'P', 'K', 0x03, 0x04, 0x14, 0, 0, 0};
    private static final byte[] OLE2 = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0};

    @Test
    void catalogCommentRowCoversImagesPlusDocuments() {
        UploadFormatSpec spec = UploadFormatCatalog.spec(UploadChannel.COMMENT_ATTACHMENT);
        assertTrue(spec.extensions().containsAll(
                java.util.Set.of(".png", ".jpg", ".pdf", ".docx", ".xlsx")),
                "comment door extension set: " + spec.extensions());
        assertTrue(spec.acceptHint().contains(".pdf") && spec.acceptHint().contains(".xlsx"),
                "accept hint lists the document family: " + spec.acceptHint());
    }

    @Test
    void documentPayloadsPassContainerSniff() {
        assertEquals("application/pdf", UploadFileTypes.validateAttachment(
                UploadChannel.COMMENT_ATTACHMENT, "规格.pdf", "", PDF));
        assertEquals(UploadFormatCatalog.spec(UploadChannel.COMMENT_ATTACHMENT)
                        .extensionToMime().get(".docx"),
                UploadFileTypes.validateAttachment(
                        UploadChannel.COMMENT_ATTACHMENT, "需求.docx", "", ZIP));
        assertEquals(UploadFormatCatalog.spec(UploadChannel.COMMENT_ATTACHMENT)
                        .extensionToMime().get(".xlsx"),
                UploadFileTypes.validateAttachment(
                        UploadChannel.COMMENT_ATTACHMENT, "数据.xlsx", null, ZIP));
    }

    @Test
    void imagesStillPassOnTheDocumentChannel() {
        assertEquals("image/png", UploadFileTypes.validateAttachment(
                UploadChannel.COMMENT_ATTACHMENT, "截图.png", "image/png", PNG));
    }

    @Test
    void legacyOle2RefusedWithSaveAsGuidance() {
        // OLE2 bytes wearing a modern extension still get the save-as pointer.
        ServiceException ex = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment(
                        UploadChannel.COMMENT_ATTACHMENT, "旧档.docx", "", OLE2));
        assertTrue(ex.getMessage().contains("旧档.docx"), "names the file: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("另存为"), "names the fix path: " + ex.getMessage());
    }

    @Test
    void disguisedTextNamedDocxRefused() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment(UploadChannel.COMMENT_ATTACHMENT,
                        "假文档.docx", "", "just plain text".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ex.getMessage().contains("假文档.docx") || ex.getMessage().contains("内容与扩展名不符"),
                "refusal names the payload mismatch: " + ex.getMessage());
    }

    @Test
    void unsupportedExtensionRefusedOnCommentDoor() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment(
                        UploadChannel.COMMENT_ATTACHMENT, "脚本.exe", "", PDF));
        assertTrue(ex.getMessage().contains("附件格式不支持"), "hint lists accepted set: " + ex.getMessage());
    }

    @Test
    void chatImageDoorStillRefusesDocuments() {
        // Legacy 3-arg door = CHAT_IMAGE channel: pdf/xlsx names are not even
        // in its extension family, so they fall on the unsupported-type refusal
        // with the image-only accept hint.
        ServiceException ex = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment("设计.pdf", "", PDF));
        assertTrue(ex.getMessage().contains("附件格式不支持") && ex.getMessage().contains(".png"),
                "image door hint stays image-only: " + ex.getMessage());
        ServiceException zip = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment("包.xlsx", "", ZIP));
        assertTrue(zip.getMessage().contains("附件格式不支持"),
                "image door refuses document names: " + zip.getMessage());
    }
}
