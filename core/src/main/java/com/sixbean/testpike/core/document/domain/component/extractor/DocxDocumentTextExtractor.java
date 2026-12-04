package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.document.domain.component.MarkdownGfmTable;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTVMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Word .docx to markdown converter. Walks the body flow: heading
 * styles map to # levels, numbered/bulleted paragraphs become list lines,
 * hyperlinks keep their anchor text, tables render through the shared GFM
 * renderer with merged-cell coverage duplicated (so every row stays
 * anchorable and the header-repetition contract works), nested tables are
 * flattened into their parent cell with a WARN, and embedded pictures
 * produce an honest placeholder line instead of vanishing. Heading and
 * text-run rules are read from {@link DocxHeadingStyle}, the same source the
 * embedded-picture scanner uses, so the two paths can never disagree.
 */
@Component
public class DocxDocumentTextExtractor implements DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(DocxDocumentTextExtractor.class);

    @Override
    public String fileType() {
        return DocumentFileTypes.TYPE_DOCX;
    }

    @Override
    public String extract(byte[] content) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(content))) {
            StringBuilder out = new StringBuilder();
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    appendParagraph(out, paragraph);
                } else if (element instanceof XWPFTable table) {
                    out.append(renderTable(table)).append('\n');
                }
            }
            return out.toString();
        }
    }

    private void appendParagraph(StringBuilder out, XWPFParagraph paragraph) {
        String text = DocxHeadingStyle.allText(paragraph).strip();
        List<String> pictures = pictureNames(paragraph);
        if (text.isEmpty() && pictures.isEmpty()) {
            return;
        }
        String prefix = DocxHeadingStyle.headingPrefix(paragraph);
        if (prefix.isEmpty() && paragraph.getCTP().getPPr() != null
                && paragraph.getCTP().getPPr().getNumPr() != null) {
            prefix = "- ";
        }
        if (!text.isEmpty()) {
            out.append(prefix).append(text).append('\n');
        }
        for (String name : pictures) {
            out.append("【图片未解析：").append(name).append("】\n");
        }
    }

    private static List<String> pictureNames(XWPFParagraph paragraph) {
        List<String> names = new ArrayList<>();
        for (XWPFRun run : paragraph.getRuns()) {
            for (XWPFPicture picture : run.getEmbeddedPictures()) {
                if (picture.getPictureData() == null) {
                    continue;
                }
                String name = picture.getPictureData().getFileName();
                if (name != null && name.contains("/")) {
                    name = name.substring(name.lastIndexOf('/') + 1);
                }
                names.add(name == null || name.isBlank() ? "未命名图片" : name);
            }
        }
        return names;
    }

    private String renderTable(XWPFTable table) {
        List<List<String>> grid = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            List<String> previous = grid.isEmpty() ? List.of() : grid.get(grid.size() - 1);
            int column = 0;
            for (XWPFTableCell cell : row.getTableCells()) {
                int span = horizontalSpan(cell);
                boolean carryFromAbove = isVerticalMergeContinue(cell) && !previous.isEmpty();
                String value = carryFromAbove && column < previous.size()
                        ? previous.get(column) : cellText(cell);
                for (int k = 0; k < span; k++) {
                    cells.add(value);
                }
                column += span;
            }
            grid.add(cells);
        }
        return MarkdownGfmTable.render(grid);
    }

    private static int horizontalSpan(XWPFTableCell cell) {
        CTTc tc = cell.getCTTc();
        CTTcPr pr = tc.isSetTcPr() ? tc.getTcPr() : null;
        if (pr != null && pr.isSetGridSpan() && pr.getGridSpan().getVal() != null) {
            return Math.max(1, pr.getGridSpan().getVal().intValue());
        }
        return 1;
    }

    /** OOXML marks a continuation cell with vMerge present and val != restart. */
    private static boolean isVerticalMergeContinue(XWPFTableCell cell) {
        CTTc tc = cell.getCTTc();
        if (!tc.isSetTcPr() || !tc.getTcPr().isSetVMerge()) {
            return false;
        }
        CTVMerge merge = tc.getTcPr().getVMerge();
        return !merge.isSetVal() || merge.getVal() == STMerge.CONTINUE;
    }

    private String cellText(XWPFTableCell cell) {
        StringBuilder text = new StringBuilder();
        for (XWPFParagraph paragraph : cell.getParagraphs()) {
            String line = DocxHeadingStyle.allText(paragraph).strip();
            if (!line.isEmpty()) {
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(line);
            }
        }
        // Nested tables are read straight off the schema tree so a freshly
        // added tbl child is never missed by a stale user-model wrapper.
        CTTc tc = cell.getCTTc();
        for (int i = 0; i < tc.sizeOfTblArray(); i++) {
            log.warn("docx nested table flattened into the parent cell (rows kept, hierarchy lost)");
            CTTbl nested = tc.getTblArray(i);
            List<String> flat = new ArrayList<>();
            for (CTRow row : nested.getTrList()) {
                List<String> cells = new ArrayList<>();
                for (CTTc inner : row.getTcList()) {
                    cells.add(nestedCellText(inner).strip());
                }
                flat.add(String.join(" / ", cells));
            }
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(String.join("<br>", flat));
        }
        return text.toString();
    }

    /** Schema-level cell text (paragraphs, direct runs and hyperlink runs). */
    private static String nestedCellText(CTTc tc) {
        StringBuilder text = new StringBuilder();
        for (CTP paragraph : tc.getPList()) {
            for (CTR run : paragraph.getRList()) {
                for (CTText t : run.getTList()) {
                    text.append(t.getStringValue());
                }
            }
            for (CTHyperlink link : paragraph.getHyperlinkList()) {
                for (CTR run : link.getRList()) {
                    for (CTText t : run.getTList()) {
                        text.append(t.getStringValue());
                    }
                }
            }
        }
        return text.toString();
    }
}
