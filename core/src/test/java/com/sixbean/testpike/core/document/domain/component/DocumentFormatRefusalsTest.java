package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the uploaded document refusals: each refusal carries
 * its stable dictionary key with the file name (and real or expected type) as
 * positional values, and the English fallback keeps the repair entry.
 */
class DocumentFormatRefusalsTest {

    @Test
    void legacyPackageCarriesFileAndFormats() {
        ServiceException refusal = DocumentFormatRefusals.legacyPackage("legacy.docx",
                "Word 97-2003", ".docx");
        assertKey(refusal, "document.format.legacy_package", "legacy.docx", "Word 97-2003", ".docx");
        assertTrue(refusal.getMessage().contains("save it as .docx"),
                "fallback sentence must name the save-as action: " + refusal.getMessage());
    }

    @Test
    void packageMismatchCarriesFileAndExpectedType() {
        ServiceException refusal = DocumentFormatRefusals.packageMismatch("trick.docx", ".docx");
        assertKey(refusal, "document.format.package_mismatch", "trick.docx", ".docx");
        assertTrue(refusal.getMessage().contains("does not match its extension"),
                "fallback sentence must name the mismatch: " + refusal.getMessage());
    }

    @Test
    void imageMismatchCarriesFileAndExpectedType() {
        ServiceException refusal = DocumentFormatRefusals.imageMismatch("fake.png", "png");
        assertKey(refusal, "document.format.image_mismatch", "fake.png", "png");
        assertTrue(refusal.getMessage().contains("Requirement Extraction"),
                "fallback sentence must name the upload entry: " + refusal.getMessage());
    }
}
