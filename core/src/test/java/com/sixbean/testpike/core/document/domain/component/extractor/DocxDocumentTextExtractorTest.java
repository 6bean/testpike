package com.sixbean.testpike.core.document.domain.component.extractor;

import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fixture = a real OOXML package written with POI in memory (headings, list,
 * hyperlink, merged wide-cell table, nested table, embedded picture), read
 * back through the converter. Contract follows the ruling: heading styles map
 * to # levels, tables become GFM with merged coverage duplicated, hyperlinks
 * keep anchor text, pictures become an honest placeholder line.
 */
class DocxDocumentTextExtractorTest {

    private static final byte[] PNG_1PX = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4"
                    + "nGP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private byte[] fixtureDocx() throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph h1 = doc.createParagraph();
            h1.setStyle("Heading1");
            h1.createRun().setText("总则");

            XWPFParagraph h3 = doc.createParagraph();
            h3.setStyle("Heading3");
            h3.createRun().setText("登录要求");

            XWPFParagraph body = doc.createParagraph();
            body.createRun().setText("用户手册见 ");
            var link = body.createHyperlinkRun("https://example.internal/manual");
            link.setText("详细设计");

            XWPFParagraph li = doc.createParagraph();
            li.getCTP().addNewPPr().addNewNumPr().addNewNumId().setVal(BigInteger.ONE);
            li.createRun().setText("支持账号密码登录");

            XWPFTable table = doc.createTable(3, 3);
            table.getRow(0).getCell(0).setText("订单编号");
            table.getRow(0).getCell(1).setText("金额");
            table.getRow(0).getCell(2).setText("状态");
            table.getRow(1).getCell(0).setText("SO-0001 这笔单据的业务说明文字".repeat(30));
            table.getRow(1).getCell(1).setText("12.50");
            table.getRow(1).getCell(2).setText("已支付");
            table.getRow(2).getCell(0).getCTTc().addNewTcPr()
                    .addNewGridSpan().setVal(BigInteger.TWO);
            table.getRow(2).getCell(0).setText("合并两列");
            table.getRow(2).getCell(2).setText("完成");

            XWPFTable outer = doc.createTable(1, 1);
            XWPFTableCell host = outer.getRow(0).getCell(0);
            host.setText("外层");
            CTTbl innerTbl = host.getCTTc().addNewTbl();
            innerTbl.addNewTr().addNewTc().addNewP().addNewR().addNewT().setStringValue("内层A");
            innerTbl.addNewTr().addNewTc().addNewP().addNewR().addNewT().setStringValue("内层B");

            XWPFParagraph picPara = doc.createParagraph();
            picPara.createRun().addPicture(new ByteArrayInputStream(PNG_1PX),
                    Document.PICTURE_TYPE_PNG, "流程图.png", 50, 50);

            doc.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void convertsBodyFlowHeadingsListsAndHyperlinkText() throws Exception {
        String md = new DocxDocumentTextExtractor().extract(fixtureDocx());
        assertTrue(md.contains("# 总则"), "level-1 heading maps to one hash");
        assertTrue(md.contains("### 登录要求"), "level-3 heading maps to three hashes");
        assertTrue(md.contains("用户手册见 详细设计"), "hyperlink keeps anchor text");
        assertTrue(md.contains("- 支持账号密码登录"), "numbered-list paragraph becomes a bullet line");
    }

    @Test
    void rendersTablesAsGfmWithMergedCoverageAndWideCells() throws Exception {
        String md = new DocxDocumentTextExtractor().extract(fixtureDocx());
        assertTrue(md.contains("| 订单编号 | 金额 | 状态 |"), "header row in column order");
        assertTrue(md.contains("| --- | --- | --- |"), "separator row present");
        assertTrue(md.contains("合并两列 | 合并两列"), "gridSpan duplicates the covered cell value");
        String wide = "SO-0001 这笔单据的业务说明文字".repeat(30);
        assertTrue(md.contains(wide), "a >480-char cell stays intact in its row");
    }

    @Test
    void flattensNestedTableAndMarksUnparsedPictures() throws Exception {
        String md = new DocxDocumentTextExtractor().extract(fixtureDocx());
        assertTrue(md.contains("内层A") && md.contains("内层B"), "nested table content survives flattened");
        assertTrue(md.contains("【图片未解析："), "picture becomes an honest placeholder line");
        assertTrue(md.contains("】"), "placeholder line is closed");
    }

    @Test
    void registryRoutesByFileTypeAndRejectsUnknown() throws Exception {
        DocumentTextExtractors registry = new DocumentTextExtractors(
                java.util.List.of(new MarkdownDocumentTextExtractor(), new DocxDocumentTextExtractor()));
        String md = registry.extract("docx", fixtureDocx());
        assertTrue(md.contains("# 总则"));
        assertTrue(registry.extract("markdown", "# hi".getBytes(StandardCharsets.UTF_8)).contains("# hi"));
        assertTrue(registry.supports("docx"));
        assertTrue(!registry.supports("xlsx"));
    }
}
