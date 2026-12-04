package com.sixbean.testpike.common.font;

import org.apache.fontbox.FontBoxFont;
import org.apache.fontbox.afm.AFMParser;
import org.apache.fontbox.afm.CharMetric;
import org.apache.fontbox.afm.FontMetrics;
import org.apache.fontbox.util.BoundingBox;

import java.awt.geom.GeneralPath;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Metrics-only view of a base-14 Type 1 font, backed by the Adobe AFM files
 * that ship inside the PDFBox artifact itself.
 *
 * Why this exists: PDFBox 2.0 resolves the Symbol and ZapfDingbats standard-14
 * singletons against ambient system fonts. On machines without those fonts it
 * silently substitutes another family (e.g. Liberation) and logs a fallback
 * warning for each name. Serving the AFM metric data directly makes the
 * behaviour deterministic on every machine and warning-free: the AFM is exactly
 * the metric set a PDF reader needs to lay out base-14 text, and the glyph
 * outlines themselves are drawn by the viewer from the standard font name that
 * the PDF carries, not from this class.
 */
final class Standard14AfmFont implements FontBoxFont {

    private static final String AFM_RESOURCE_DIR = "/org/apache/pdfbox/resources/afm/";
    private static final List<Number> STANDARD_FONT_MATRIX =
            Arrays.asList(0.001, 0.0, 0.0, 0.001, 0.0, 0.0);

    private final FontMetrics metrics;
    private final Set<String> glyphNames;

    private Standard14AfmFont(FontMetrics metrics, Set<String> glyphNames) {
        this.metrics = metrics;
        this.glyphNames = glyphNames;
    }

    /**
     * Loads the AFM metric data bundled with PDFBox for the given base-14
     * PostScript name.
     *
     * @return the provisioned font, or null when the PDFBox artifact does not
     *         expose the expected resource (callers then keep the default
     *         resolution behaviour instead of failing the render)
     */
    static Standard14AfmFont load(String baseFont) {
        try (InputStream afm = Standard14AfmFont.class
                .getResourceAsStream(AFM_RESOURCE_DIR + baseFont + ".afm")) {
            if (afm == null) {
                return null;
            }
            FontMetrics parsed = new AFMParser(afm).parse();
            Set<String> names = new HashSet<>();
            for (CharMetric charMetric : parsed.getCharMetrics()) {
                names.add(charMetric.getName());
            }
            return new Standard14AfmFont(parsed, names);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Override
    public String getName() {
        return metrics.getFontName();
    }

    @Override
    public BoundingBox getFontBBox() {
        return metrics.getFontBBox();
    }

    @Override
    public List<Number> getFontMatrix() {
        return STANDARD_FONT_MATRIX;
    }

    /**
     * AFM files carry metric data only, so no outline is available. PDFBox
     * never asks a standard-14 font for outlines through this interface (the
     * engine takes its own bundled-AFM branch for heights), hence an empty
     * path is the honest answer rather than a fabricated one.
     */
    @Override
    public GeneralPath getPath(String glyphName) {
        return new GeneralPath();
    }

    @Override
    public float getWidth(String glyphName) {
        return metrics.getCharacterWidth(glyphName);
    }

    @Override
    public boolean hasGlyph(String glyphName) {
        return glyphNames.contains(glyphName);
    }
}
