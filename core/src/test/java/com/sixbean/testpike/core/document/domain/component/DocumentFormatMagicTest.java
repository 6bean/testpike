package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Magic-number gate for OOXML package types: the declared extension
 * must agree with the actual bytes. An OLE2 compound file behind a .docx
 * name is the classic Word 97-2003 rename and gets the save-as guidance;
 * arbitrary bytes get the masquerade refusal.
 */
class DocumentFormatMagicTest {

    private static final byte[] OLE2 = new byte[] {
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};

    private static final byte[] ZIP = "PK\u0003\u0004 fake zip stream".getBytes(StandardCharsets.UTF_8);

    @Test
    void ole2BytesBehindOfficeExtensionGetSaveAsGuidance() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DocumentFormatMagic.assertPackageMatches("docx", OLE2, "旧文档.docx"));
        assertTrue(ex.getMessage().contains("旧文档.docx"), "names the file");
        assertTrue(ex.getMessage().contains("Word 97-2003"), "names the real format");
        assertTrue(ex.getMessage().contains("save it as"), "names the repair action");
    }

    @Test
    void nonZipBytesBehindOfficeExtensionAreRefusedAsMasquerade() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DocumentFormatMagic.assertPackageMatches("docx",
                        "plain text pretending".getBytes(StandardCharsets.UTF_8), "trick.docx"));
        assertTrue(ex.getMessage().contains("trick.docx"), "names the file");
        assertTrue(ex.getMessage().contains("does not match its extension"), "names the mismatch cause");
    }

    @Test
    void ole2BytesBehindSpreadsheetExtensionGetNameTheirOwnTarget() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DocumentFormatMagic.assertPackageMatches("xlsx", OLE2, "旧表.xlsx"));
        assertTrue(ex.getMessage().contains("旧表.xlsx"), "names the file");
        assertTrue(ex.getMessage().contains("save it as .xlsx"), "xlsx guidance names xlsx: " + ex.getMessage());
        ServiceException pptEx = assertThrows(ServiceException.class,
                () -> DocumentFormatMagic.assertPackageMatches("pptx", OLE2, "旧演示.pptx"));
        assertTrue(pptEx.getMessage().contains("save it as .pptx"), "pptx guidance names pptx");
    }

    @Test
    void zipPackagePassesAndNonPackageTypesAreUntouched() {
        assertDoesNotThrow(() -> DocumentFormatMagic.assertPackageMatches("docx", ZIP, "ok.docx"));
        assertDoesNotThrow(() -> DocumentFormatMagic.assertPackageMatches("markdown", OLE2, "raw.md"));
        assertDoesNotThrow(() -> DocumentFormatMagic.assertPackageMatches("pdf",
                "%PDF-1.4".getBytes(StandardCharsets.UTF_8), "spec.pdf"));
    }
}
