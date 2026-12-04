package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.document.domain.component.MarkdownGfmTable;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * PowerPoint .pptx to markdown converter: each slide becomes a
 * "## " heading (the slide title placeholder when present, an honest positional
 * name otherwise), text boxes render their paragraph lines in shape order, and
 * table shapes go through the shared GFM renderer with horizontal/vertical
 * spans duplicated like the docx converter. Embedded pictures keep the same
 * honest placeholder line as docx instead of vanishing.
 */
@Component
public class PptxDocumentTextExtractor implements DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(PptxDocumentTextExtractor.class);

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_PPTX;
    }

    @Override
    public String extract(byte[] content) throws IOException {
        try (XMLSlideShow ppt = new XMLSlideShow(new ByteArrayInputStream(content))) {
            StringBuilder out = new StringBuilder();
            List<XSLFSlide> slides = ppt.getSlides();
            for (int i = 0; i < slides.size(); i++) {
                XSLFSlide slide = slides.get(i);
                String title = slideTitle(slide);
                out.append("## ").append(title == null ? "幻灯片" + (i + 1) : title).append('\n');
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTable table) {
                        String rendered = renderTable(table);
                        if (!rendered.isEmpty()) {
                            out.append(rendered).append('\n');
                        }
                    } else if (shape instanceof XSLFPictureShape picture) {
                        out.append("【图片未解析：").append(pictureName(picture)).append("】\n");
                    } else if (shape instanceof XSLFTextShape textShape) {
                        appendText(out, textShape, title);
                    }
                }
            }
            return out.toString();
        }
    }

    private static String slideTitle(XSLFSlide slide) {
        try {
            String title = slide.getTitle();
            return title == null || title.isBlank() ? null : title.strip();
        } catch (Exception e) {
            log.warn("pptx slide title placeholder unreadable, positional heading used", e);
            return null;
        }
    }

    /** Emits paragraph lines; the title placeholder itself is only in the heading. */
    private static void appendText(StringBuilder out, XSLFTextShape shape, String title) {
        for (XSLFTextParagraph paragraph : shape.getTextParagraphs()) {
            String line = paragraph.getText() == null ? "" : paragraph.getText().strip();
            if (line.isEmpty() || line.equals(title)) {
                continue;
            }
            out.append(line).append('\n');
        }
    }

    private static String pictureName(XSLFPictureShape picture) {
        if (picture.getPictureData() != null && picture.getPictureData().getFileName() != null) {
            String name = picture.getPictureData().getFileName();
            return name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        }
        return "未命名图片";
    }

    /**
     * Grid built from the row/column spans: the anchor value covers its whole
     * span so every column keeps a value (per-row anchoring contract),
     * and merge-continuation cells inherit from the already filled slot.
     */
    private String renderTable(XSLFTable table) {
        List<org.apache.poi.xslf.usermodel.XSLFTableRow> rows = table.getRows();
        if (rows.isEmpty()) {
            return "";
        }
        int width = 0;
        for (var row : rows) {
            int w = 0;
            for (XSLFTableCell cell : row.getCells()) {
                w += Math.max(1, cell.getGridSpan());
            }
            width = Math.max(width, w);
        }
        String[][] grid = new String[rows.size()][width];
        for (int r = 0; r < rows.size(); r++) {
            int col = 0;
            for (XSLFTableCell cell : rows.get(r).getCells()) {
                while (col < width && grid[r][col] != null) {
                    col++;
                }
                if (col >= width) {
                    break;
                }
                String value = cell.getText() == null ? "" : cell.getText().strip();
                if (cell.isMerged()) {
                    String carry = col > 0 && grid[r][col - 1] != null
                            ? grid[r][col - 1]
                            : r > 0 && grid[r - 1][col] != null ? grid[r - 1][col] : value;
                    grid[r][col] = carry;
                    col++;
                    continue;
                }
                int hspan = Math.max(1, cell.getGridSpan());
                int vspan = Math.max(1, cell.getRowSpan());
                for (int rr = r; rr < Math.min(rows.size(), r + vspan); rr++) {
                    for (int cc = col; cc < Math.min(width, col + hspan); cc++) {
                        grid[rr][cc] = value;
                    }
                }
                col += hspan;
            }
        }
        List<List<String>> dataRows = new ArrayList<>();
        for (String[] row : grid) {
            List<String> cells = new ArrayList<>();
            boolean blank = true;
            for (String value : row) {
                String v = value == null ? "" : value;
                cells.add(v);
                if (!v.isBlank()) {
                    blank = false;
                }
            }
            if (!blank) {
                dataRows.add(cells);
            }
        }
        return dataRows.isEmpty() ? "" : MarkdownGfmTable.render(dataRows);
    }
}
