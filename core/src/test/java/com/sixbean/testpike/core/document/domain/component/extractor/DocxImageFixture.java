package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.util.Sha256Hex;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Shared POI fixture builder for every embedded-picture test on this chain:
 * one builder for the scanner contract and the upload wiring contract alike
 * (a copied fixture block would drift the moment either contract moves).
 * Produces real OOXML packages in memory so tests exercise genuine part
 * relationships rather than stubs.
 */
public final class DocxImageFixture {

    private DocxImageFixture() {
    }

    /** A deterministic tiny PNG so byte hashes are stable across runs. */
    public static byte[] png(int width, int height, int rgb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, rgb);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    public static String sha256(byte[] data) {
        return Sha256Hex.of(data);
    }

    /**
     * Heading + picture + filler + page break + duplicate reference of the
     * first picture + a second picture inside a table cell. Three references,
     * two unique byte contents — the shape both the scanner dedupe and the
     * asset-row persistence are pinned against.
     */
    public static byte[] checkoutFlow(byte[] alpha, byte[] beta) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph heading = doc.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("Checkout flow");

            XWPFParagraph withImage = doc.createParagraph();
            addPicture(withImage, alpha, "proto-login.png");

            XWPFParagraph filler = doc.createParagraph();
            filler.createRun().setText("Payment rules continue below.");

            XWPFParagraph paged = doc.createParagraph();
            paged.createRun().addBreak(BreakType.PAGE);
            addPicture(paged, alpha, "proto-login-copy.png");

            XWPFTable table = doc.createTable(1, 1);
            XWPFTableCell cell = table.getRow(0).getCell(0);
            addPicture(cell.getParagraphs().get(0), beta, "proto-payment.png");

            doc.write(out);
            return out.toByteArray();
        }
    }

    /** Heading + one picture of arbitrary bytes — the oversize-gate shape. */
    public static byte[] singlePicture(byte[] picture, String fileName) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph heading = doc.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("Prototype lab");
            XWPFParagraph body = doc.createParagraph();
            body.createRun().setText("One picture below the heading.");
            addPicture(doc.createParagraph(), picture, fileName);
            doc.write(out);
            return out.toByteArray();
        }
    }

    private static void addPicture(XWPFParagraph paragraph, byte[] data, String fileName)
            throws Exception {
        XWPFRun run = paragraph.createRun();
        run.addPicture(new ByteArrayInputStream(data), Document.PICTURE_TYPE_PNG, fileName,
                Units.toEMU(64), Units.toEMU(48));
    }
}
