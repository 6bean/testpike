package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureData;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the pptx converter: each slide becomes a "## "
 * heading (the slide title when the file carries one, an honest positional
 * name otherwise), text boxes render their paragraph lines, table shapes go
 * through the shared GFM renderer, and embedded pictures produce the same
 * honest placeholder line the docx converter emits.
 */
class PptxDocumentTextExtractorTest {

    private static final byte[] TINY_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    private final PptxDocumentTextExtractor extractor = new PptxDocumentTextExtractor();

    @Test
    void consumesThePptxFileTypeKey() {
        assertEquals(DocumentFileTypes.TYPE_PPTX, extractor.fileType());
    }

    @Test
    void slidesBecomeHeadingsAndTextBoxLinesInOrder() throws IOException {
        byte[] bytes;
        try (XMLSlideShow ppt = new XMLSlideShow()) {
            XSLFSlide first = ppt.createSlide();
            XSLFTextBox box = first.createTextBox();
            box.setText("登录流程说明");
            XSLFSlide second = ppt.createSlide();
            second.createTextBox().setText("订单查询接口");
            bytes = toBytes(ppt);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("## 幻灯片1"), "positional heading when no title: " + out);
        assertTrue(out.contains("## 幻灯片2"), "second slide heading: " + out);
        assertTrue(out.indexOf("登录流程说明") < out.indexOf("订单查询接口"),
                "slide order preserved");
        assertTrue(out.contains("登录流程说明\n"), "paragraph on its own line");
    }

    @Test
    void tableShapeRendersThroughTheSharedGfmRenderer() throws IOException {
        byte[] bytes;
        try (XMLSlideShow ppt = new XMLSlideShow()) {
            XSLFSlide slide = ppt.createSlide();
            XSLFTable table = slide.createTable(2, 2);
            XSLFTableCell head = table.getRows().get(0).getCells().get(0);
            head.setText("功能");
            table.getRows().get(0).getCells().get(1).setText("角色");
            table.getRows().get(1).getCells().get(0).setText("登录");
            table.getRows().get(1).getCells().get(1).setText("访客");
            bytes = toBytes(ppt);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("| 功能 | 角色 |"), "table header row: " + out);
        assertTrue(out.contains("| --- | --- |"), "separator row keeps the header-repetition contract");
        assertTrue(out.contains("| 登录 | 访客 |"), "table data row");
    }

    @Test
    void embeddedPictureGetsTheHonestPlaceholderLine() throws IOException {
        byte[] bytes;
        try (XMLSlideShow ppt = new XMLSlideShow()) {
            XSLFSlide slide = ppt.createSlide();
            XSLFPictureData data = ppt.addPicture(TINY_PNG, PictureData.PictureType.PNG);
            slide.createPicture(data);
            bytes = toBytes(ppt);
        }
        String out = extractor.extract(bytes);
        assertTrue(out.contains("【图片未解析："), "picture never vanishes silently: " + out);
    }

    private static byte[] toBytes(XMLSlideShow ppt) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ppt.write(bos);
        return bos.toByteArray();
    }
}
