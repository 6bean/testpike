package com.sixbean.testpike.core.document.domain.component.extractor;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the embedded-image harvest: every picture carried inside a
 * .docx body flow is produced once per unique byte content (sha256 dedupe),
 * with an honest anchor trail — the nearest preceding heading, the body-flow
 * paragraph ordinal and a best-effort page number derived from explicit page
 * breaks. The fixture is a real OOXML package written with POI in memory, so
 * the scanner is exercised against genuine part relationships, not stubs.
 */
class DocxEmbeddedImageScannerTest {

    private final DocxEmbeddedImageScanner scanner = new DocxEmbeddedImageScanner();

    @Test
    void scansUniqueAnchoredImagesAcrossParagraphsAndTableCells() throws Exception {
        byte[] alpha = DocxImageFixture.png(32, 32, 0x204060);
        byte[] beta = DocxImageFixture.png(64, 48, 0x604020);
        byte[] docx = DocxImageFixture.checkoutFlow(alpha, beta);

        List<EmbeddedImageAsset> assets = scanner.scan(docx);

        // Two distinct byte contents inside a three-reference document:
        // the duplicate reference must be folded by hash, not appended twice.
        assertEquals(2, assets.size());

        EmbeddedImageAsset first = assets.get(0);
        assertEquals("proto-login.png", first.fileName());
        assertEquals("png", first.mediaType());
        assertEquals(alpha.length, first.byteSize());
        assertEquals(DocxImageFixture.sha256(alpha), first.sha256());
        assertEquals(1, first.pageNo());
        assertEquals("Checkout flow", first.anchorHeading());
        assertTrue(first.paraIndex() >= 1);

        EmbeddedImageAsset second = assets.get(1);
        assertEquals("proto-payment.png", second.fileName());
        assertEquals(DocxImageFixture.sha256(beta), second.sha256());
        assertEquals(beta.length, second.byteSize());
        // The explicit page break precedes the table, so the cell image lands
        // on page 2 while keeping the still-current heading as its anchor.
        assertEquals(2, second.pageNo());
        assertEquals("Checkout flow", second.anchorHeading());
    }

    @Test
    void textOnlyDocumentYieldsNoImageAssets() throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph paragraph = doc.createParagraph();
            paragraph.createRun().setText("No pictures here at all.");
            doc.write(out);
            assertTrue(scanner.scan(out.toByteArray()).isEmpty());
        }
    }
}
