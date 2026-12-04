package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Final format-set contract of the document chain: plain text and csv join
 * the accepted types (csv renders downstream as a GFM table through the
 * shared table renderer), the bare-token gate stays aligned with the same
 * set, and every refusal wording advertises it.
 */
class DocumentFileTypesTextCsvTest {

    @Test
    void resolvesTxtAndCsvExtensionsToCanonicalTypes() {
        assertEquals(DocumentFileTypes.TYPE_TXT, DocumentFileTypes.resolve("操作手册.txt"));
        assertEquals(DocumentFileTypes.TYPE_CSV, DocumentFileTypes.resolve("参数表.CSV"));
    }

    @Test
    void bareTokenGateAcceptsTxtAndCsv() {
        assertDoesNotThrow(() -> DocumentFileTypes.requireSupported(".txt"));
        assertDoesNotThrow(() -> DocumentFileTypes.requireSupported("csv"));
    }

    @Test
    void supportedSetAndAcceptTokensCarryTxtAndCsv() {
        assertTrue(DocumentFileTypes.supportedTypes().contains(DocumentFileTypes.TYPE_TXT));
        assertTrue(DocumentFileTypes.supportedTypes().contains(DocumentFileTypes.TYPE_CSV));
        assertTrue(DocumentFileTypes.acceptedExtensionTokens().contains("txt"));
        assertTrue(DocumentFileTypes.acceptedExtensionTokens().contains("csv"));
    }

    @Test
    void refusalWordingAdvertisesTxtAndCsv() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.requireSupported(".zip"));
        assertTrue(refused.getMessage().contains("txt") && refused.getMessage().contains("csv"),
                "refusal must list the final accepted set, got: " + refused.getMessage());
        ServiceException noExt = assertThrows(ServiceException.class,
                () -> DocumentFileTypes.resolve("noextension"));
        assertTrue(noExt.getMessage().contains("txt") && noExt.getMessage().contains("csv"),
                "no-extension refusal must list the same set, got: " + noExt.getMessage());
    }
}
