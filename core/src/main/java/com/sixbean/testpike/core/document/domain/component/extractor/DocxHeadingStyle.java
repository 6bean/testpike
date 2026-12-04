package com.sixbean.testpike.core.document.domain.component.extractor;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

/**
 * Shared heading/text rules for the Word body flow. The markdown extractor
 * needs the hash prefix, the picture scanner needs the heading text as an
 * anchor; both read this one source so the definition of "heading" can never
 * drift between the text path and the asset path.
 */
final class DocxHeadingStyle {

    private DocxHeadingStyle() {
    }

    /** Markdown hash prefix for a heading-styled paragraph ("" when not a heading). */
    static String headingPrefix(XWPFParagraph paragraph) {
        String style = paragraph.getStyle() == null ? ""
                : paragraph.getStyle().toLowerCase().replace(" ", "");
        for (int level = 1; level <= 6; level++) {
            if (style.equals("heading" + level)) {
                return "#".repeat(level) + " ";
            }
        }
        if (paragraph.getCTP().getPPr() != null && paragraph.getCTP().getPPr().getOutlineLvl() != null) {
            int level = paragraph.getCTP().getPPr().getOutlineLvl().getVal().intValue() + 1;
            if (level >= 1 && level <= 6) {
                return "#".repeat(level) + " ";
            }
        }
        return "";
    }

    /**
     * Text of a heading-styled paragraph, or null when the paragraph is not a
     * heading (or a heading with no text — a heading mark alone is no anchor).
     */
    static String headingText(XWPFParagraph paragraph) {
        if (headingPrefix(paragraph).isEmpty()) {
            return null;
        }
        String text = allText(paragraph).strip();
        return text.isEmpty() ? null : text;
    }

    /** Captures every text run of the paragraph, including hyperlink runs. */
    static String allText(XWPFParagraph paragraph) {
        StringBuilder text = new StringBuilder();
        for (XWPFRun run : paragraph.getRuns()) {
            String chunk = run.getText(0);
            if (chunk != null) {
                text.append(chunk);
            }
        }
        return text.toString();
    }
}
