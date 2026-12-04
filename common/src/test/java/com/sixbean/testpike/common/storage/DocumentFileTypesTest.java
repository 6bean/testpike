package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the document-chain file-type rules:
 * extension to canonical type, display-name stripping, storage suffix and
 * content-type mapping. Legacy OLE2 office extensions are refused with the
 * three-element guidance (name, cause, literal repair path).
 */
class DocumentFileTypesTest {

    @Test
    void resolvesSupportedExtensionsCaseInsensitively() {
        assertEquals("pdf", DocumentFileTypes.resolve("spec.PDF"));
        assertEquals("markdown", DocumentFileTypes.resolve("需求说明.md"));
        assertEquals("markdown", DocumentFileTypes.resolve("notes.markdown"));
        assertEquals("docx", DocumentFileTypes.resolve("Design_Spec.DOCX"));
        assertEquals("xlsx", DocumentFileTypes.resolve("数据字典.XLSX"));
        assertEquals("pptx", DocumentFileTypes.resolve("评审汇报.PPTX"));
    }

    @Test
    void refusesLegacyExcelAndPowerPointExtensionsWithPerFormatGuidance() {
        ServiceException xls = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("旧表.xls"));
        assertTrue(xls.getMessage().contains("另存为 .xlsx"), "names the xlsx target: " + xls.getMessage());
        ServiceException ppt = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("旧演示.ppt"));
        assertTrue(ppt.getMessage().contains("另存为 .pptx"), "names the pptx target: " + ppt.getMessage());
    }

    @Test
    void refusesLegacyOleExtensionsWithSaveAsGuidance() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("老需求.doc"));
        assertTrue(ex.getMessage().contains(".doc"), "names the offending extension");
        assertTrue(ex.getMessage().contains("另存为"), "names the repair action");
        assertTrue(ex.getMessage().contains(".docx"), "names the target format");
    }

    @Test
    void refusesUnknownExtensionNamingSupportedSet() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("backup.zip"));
        assertTrue(ex.getMessage().contains(".zip"), "names the offending extension");
        assertTrue(ex.getMessage().contains("仅支持"), "lists the supported set");
    }

    @Test
    void refusesFilesWithoutExtension() {
        assertThrows(ServiceException.class, () -> DocumentFileTypes.resolve("README"));
        assertThrows(ServiceException.class, () -> DocumentFileTypes.resolve(null));
    }

    @Test
    void stripExtensionRemovesTheActualSuffix() {
        assertEquals("notes", DocumentFileTypes.stripExtension("notes.docx"));
        assertEquals("spec", DocumentFileTypes.stripExtension("spec.md"));
        assertEquals("a.b", DocumentFileTypes.stripExtension("a.b.markdown"));
    }

    /** Every refusal carries the stable key plus the positional values the locale sentence interpolates. */
    @Test
    void refusalsCarryLocalizableKeys() {
        ServiceException noExt = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("需求说明")); // no-cjk-keep: fixture filename exercises the non-ASCII input path, not a code-side string
        assertEquals("document.format.type_missing", noExt.getMessageKey());

        ServiceException badExt = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("spec.zip"));
        assertEquals("document.format.type_unsupported", badExt.getMessageKey());
        assertEquals("zip", badExt.getParams()[0]);

        ServiceException legacy = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("plan.ppt"));
        assertEquals("document.format.type_legacy", legacy.getMessageKey());
        assertEquals("ppt", legacy.getParams()[0]);
        assertEquals("pptx", legacy.getParams()[1]);

        ServiceException token = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.requireSupported("zip"));
        assertEquals("document.format.type_token_unsupported", token.getMessageKey());
        assertEquals("zip", token.getParams()[0]);
    }

    @Test
    void storageSuffixAndContentTypeCoverEveryWiredType() {
        assertEquals(".pdf", DocumentFileTypes.storageSuffix("pdf"));
        assertEquals(".md", DocumentFileTypes.storageSuffix("markdown"));
        assertEquals(".docx", DocumentFileTypes.storageSuffix("docx"));
        assertEquals(".xlsx", DocumentFileTypes.storageSuffix("xlsx"));
        assertEquals(".pptx", DocumentFileTypes.storageSuffix("pptx"));
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                DocumentFileTypes.contentType("xlsx"));
        assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation",
                DocumentFileTypes.contentType("pptx"));
        assertEquals("application/pdf", DocumentFileTypes.contentType("pdf"));
        assertEquals("text/markdown", DocumentFileTypes.contentType("markdown"));
        assertEquals("application/vnd.openxmlformats-officedocument"
                + ".wordprocessingml.document", DocumentFileTypes.contentType("docx"));
    }
}
