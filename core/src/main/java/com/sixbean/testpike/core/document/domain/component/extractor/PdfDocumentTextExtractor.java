package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * PDF text layer extraction — the same PDFBox path the service used inline
 * before the registry split, moved verbatim so existing behaviour is
 * byte-identical (regression guard).
 */
@Component
public class PdfDocumentTextExtractor implements DocumentTextExtractor {

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_PDF;
    }

    @Override
    public String extract(byte[] content) throws IOException {
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(content))) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        }
    }
}
