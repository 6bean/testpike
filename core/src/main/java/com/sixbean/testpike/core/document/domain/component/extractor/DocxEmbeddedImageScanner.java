package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.util.Sha256Hex;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHyperlink;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Harvests every embedded picture out of a .docx body flow with an honest
 * anchor trail and folds byte-identical references through a sha256 dedupe.
 *
 * The walk covers paragraphs, hyperlink runs and table-cell paragraphs in
 * strict document order. The page number is best-effort: Word stores no
 * reflowable pagination in the file, so it is 1 plus the explicit page breaks
 * (w:br type=page) and saved render marks (lastRenderedPageBreak) counted
 * before the picture. The heading anchor is the nearest preceding
 * heading-style paragraph, so a picture below a section title keeps pointing
 * at that section even after dedupe folds a repeated reference.
 *
 * The scanner is pure computation over the uploaded bytes: size gates and
 * storage dispatch stay on the calling chain, which reuses the shared image
 * size hot-key gate and the single-image transcription channel unchanged.
 */
@Component
public class DocxEmbeddedImageScanner {

    private static final String W_NS =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    /** Unique assets in first-reference order, keyed by the sha256 dedupe. */
    public List<EmbeddedImageAsset> scan(byte[] docxContent) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docxContent))) {
            DocxImageScanState state = new DocxImageScanState();
            Map<String, EmbeddedImageAsset> unique = new LinkedHashMap<>();
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    visitParagraph(paragraph, state, unique);
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            for (XWPFParagraph paragraph : cell.getParagraphs()) {
                                visitParagraph(paragraph, state, unique);
                            }
                        }
                    }
                }
            }
            return new ArrayList<>(unique.values());
        }
    }

    private void visitParagraph(XWPFParagraph paragraph, DocxImageScanState state,
                                Map<String, EmbeddedImageAsset> unique) {
        state.paraIndex++;
        String heading = DocxHeadingStyle.headingText(paragraph);
        if (heading != null) {
            state.heading = heading;
        }
        // Identity map of schema node -> user-model wrapper, so the ordered
        // walk below resolves every run (including runs nested under
        // hyperlinks) through POI's own part machinery.
        Map<CTR, XWPFRun> wrappers = new IdentityHashMap<>();
        for (XWPFRun run : paragraph.getRuns()) {
            wrappers.putIfAbsent(run.getCTR(), run);
        }
        for (CTR ctr : orderedRuns(paragraph.getCTP())) {
            state.pageBreaks += countPageBreaks(ctr);
            XWPFRun run = wrappers.get(ctr);
            if (run == null) {
                continue;
            }
            for (XWPFPicture picture : run.getEmbeddedPictures()) {
                XWPFPictureData data = picture.getPictureData();
                if (data == null || data.getData() == null || data.getData().length == 0) {
                    continue;
                }
                // The picture description carries the label the authoring
                // application recorded (POI stores the uploaded file name
                // there), which is far more useful than the media part name.
                remember(data, picture.getDescription(), state, unique);
            }
        }
    }

    /**
     * Every w:r of the paragraph in strict document order, including runs
     * nested under hyperlinks and content controls. Falls back to the direct +
     * hyperlink schema lists when the XPath walk yields nothing, so a
     * selection problem can never silently drop pictures.
     */
    private static List<CTR> orderedRuns(CTP ctp) {
        List<CTR> walked = new ArrayList<>();
        XmlCursor cursor = ctp.newCursor();
        try {
            cursor.selectPath("declare namespace w='" + W_NS + "' .//w:r");
            while (cursor.hasNextSelection()) {
                cursor.toNextSelection();
                XmlObject obj = cursor.getObject();
                if (obj instanceof CTR ctr) {
                    walked.add(ctr);
                }
            }
        } catch (UnsupportedOperationException | IllegalStateException e) {
            // Selection engines differ across XmlBeans builds; an unusable
            // XPath falls back to the schema lists instead of losing pictures.
            walked.clear();
        } finally {
            cursor.dispose();
        }
        if (!walked.isEmpty()) {
            return walked;
        }
        List<CTR> fallback = new ArrayList<>(ctp.getRList());
        for (CTHyperlink link : ctp.getHyperlinkList()) {
            fallback.addAll(link.getRList());
        }
        return fallback;
    }

    /** Explicit page breaks plus Word's saved render marks on this run. */
    private static int countPageBreaks(CTR ctr) {
        int count = 0;
        for (CTBr br : ctr.getBrList()) {
            if (br.getType() == STBrType.PAGE) {
                count++;
            }
        }
        String mark = "lastRenderedPageBreak";
        String xml = ctr.toString();
        int at = 0;
        while ((at = xml.indexOf(mark, at)) >= 0) {
            count++;
            at += mark.length();
        }
        return count;
    }

    private void remember(XWPFPictureData data, String label, DocxImageScanState state,
                          Map<String, EmbeddedImageAsset> unique) {
        byte[] content = data.getData();
        String hash = Sha256Hex.of(content);
        if (unique.containsKey(hash)) {
            return;
        }
        String fileName = resolveFileName(label, data, unique.size() + 1);
        unique.put(hash, new EmbeddedImageAsset(fileName, mediaType(fileName, data), hash,
                content.length, 1 + state.pageBreaks, state.paraIndex, state.heading, content));
    }

    /**
     * Prefers the author-visible picture label over the internal media part
     * name, so a harvested asset keeps a meaningful file name through the
     * confirmation queue; worst case a positional name with the real type.
     */
    private static String resolveFileName(String label, XWPFPictureData data, int ordinal) {
        String name = cleanName(label);
        if (name == null) {
            name = cleanName(data.getFileName());
        }
        return name != null ? name : "embedded-" + ordinal + "." + typeExtension(data);
    }

    /** Extension from the resolved name when present, else the picture type. */
    private static String mediaType(String fileName, XWPFPictureData data) {
        String name = fileName.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return name.substring(dot + 1);
        }
        return typeExtension(data);
    }

    /** Picture type code to extension token; unknown codes report png honestly. */
    private static String typeExtension(XWPFPictureData data) {
        try {
            String token = PictureType.findByOoxmlId(data.getPictureType()).name()
                    .toLowerCase(Locale.ROOT);
            return "jpeg".equals(token) ? "jpg" : token;
        } catch (IllegalArgumentException e) {
            return "png";
        }
    }

    /** Last path segment of a part/drawing name; null when blank. */
    private static String cleanName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String name = raw;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return name.isBlank() ? null : name;
    }
}
