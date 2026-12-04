package com.sixbean.testpike.core.document.domain.component.extractor;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Page-count probe for the scanned-PDF routing decision. Runs only on the
 * already-empty extraction branch, so the extra PDFBox load never sits on
 * the happy path. A document that cannot be re-opened yields 0 pages and
 * the policy then judges from the extracted text alone.
 */
@Component
public class PdfPageCountProbe {

    public int countPages(byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length == 0) {
            return 0;
        }
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(pdfBytes))) {
            return doc.getNumberOfPages();
        } catch (IOException unreadable) {
            return 0;
        }
    }
}
