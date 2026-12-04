package com.sixbean.testpike.core.common.domain.component;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import com.sixbean.testpike.common.font.Standard14FontProvisioner;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the font carriage of the shared HTML-to-PDF renderer.
 *
 * The bundled CJK font used to ship a cmap format 14 (Unicode variation
 * selectors) subtable that Apache FontBox cannot parse: every font load logged
 * "Format 14 cmap table is not supported and will be ignored" and the
 * variation data is useless for PDF output. The shipped font is normalized to
 * format 4/6/12 subtables, so the font-parsing stream must stay warning-free
 * while the text lands on the embedded TrueType font (never a .notdef blank).
 *
 * openhtmltopdf always instantiates its built-in base-14 font store, and
 * PDFBox 2.0.x resolved Symbol/ZapfDingbats against whatever the ambient
 * system fonts happened to provide, logging one "Using fallback font
 * LiberationSans" warning pair per JVM at first class initialization. The
 * renderer now provisions those two names from the AFM metric data bundled
 * inside PDFBox itself, so the substitution is deterministic on every machine
 * and no fallback warning is produced. Both conditions are asserted: the
 * installed mapper must actually serve the provisioned fonts (positive
 * control, so an empty warning list can never be a vacuous pass) and neither
 * font logger may record a warning-level event during rendering.
 */
class PdfHtmlRendererFontEmbeddingTest {

    @Test
    void renderLoadsFontsWithoutCmapWarningsAndDrawsEmbeddedText() throws Exception {
        Logger fontboxLogger = (Logger) LoggerFactory.getLogger("org.apache.fontbox");
        Logger type1Logger = (Logger) LoggerFactory.getLogger("org.apache.pdfbox.pdmodel.font.PDType1Font");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setName("fontParseProbe");
        appender.start();
        fontboxLogger.addAppender(appender);
        ListAppender<ILoggingEvent> fallbackAppender = new ListAppender<>();
        fallbackAppender.setName("fallbackProbe");
        fallbackAppender.start();
        type1Logger.addAppender(fallbackAppender);
        try {
            // Deterministic ordering, independent of which test ran first in
            // a shared JVM: run the same provisioning hook the renderer entry
            // uses, then trigger the once-per-JVM standard-14 initialization
            // inside this capture window. With the wrapper installed that
            // initialization logs nothing; if it ever regresses, the warning
            // pair below catches it.
            Standard14FontProvisioner.install();
            Class.forName("org.apache.pdfbox.pdmodel.font.PDType1Font");
            // Positive control: the installed mapper must really serve the
            // two base-14 names from bundled AFM metrics without fallback,
            // independent of class-initialization order in this JVM.
            org.apache.pdfbox.pdmodel.font.FontMapping<org.apache.fontbox.FontBoxFont> symbolMapping =
                    FontMappers.instance().getFontBoxFont("Symbol", null);
            assertFalse(symbolMapping.isFallback(), "Symbol resolved through fallback path");
            assertTrue("Symbol".equals(symbolMapping.getFont().getName()),
                    "unexpected Symbol metric font: " + symbolMapping.getFont().getName());
            org.apache.pdfbox.pdmodel.font.FontMapping<org.apache.fontbox.FontBoxFont> dingbatsMapping =
                    FontMappers.instance().getFontBoxFont("ZapfDingbats", null);
            assertFalse(dingbatsMapping.isFallback(), "ZapfDingbats resolved through fallback path");

            String html = "<html><head><style>body { font-family: \"Noto Sans SC\", sans-serif; }</style></head><body>"
                    + "<h1>报告 Summary 2026</h1>"
                    + "<p>中文标题：接口变更波及分析，通过率 98.6%。</p>"
                    + "<p>Latin text with digits 0123456789 and math signs × ÷ ≤ ≥ → ✓.</p>"
                    + "</body></html>";
            byte[] pdf = PdfHtmlRenderer.render(html);
            assertTrue(pdf.length > 1000, "renderer produced an empty or trivial document");

            List<String> fontParseWarnings = new ArrayList<>();
            for (ILoggingEvent event : appender.list) {
                if (event.getLevel().isGreaterOrEqual(Level.WARN)) {
                    fontParseWarnings.add(event.getFormattedMessage());
                }
            }
            assertTrue(fontParseWarnings.isEmpty(), "font parsing warnings: " + fontParseWarnings);

            List<String> fallbackWarnings = new ArrayList<>();
            for (ILoggingEvent event : fallbackAppender.list) {
                if (event.getLevel().isGreaterOrEqual(Level.WARN)) {
                    fallbackWarnings.add(event.getFormattedMessage());
                }
            }
            assertTrue(fallbackWarnings.isEmpty(), "base-14 fallback warnings: " + fallbackWarnings);

            boolean embeddedSeen = false;
            try (PDDocument document = PDDocument.load(pdf)) {
                assertTrue(document.getNumberOfPages() >= 1, "rendered PDF has no pages");
                for (PDPage page : document.getPages()) {
                    if (page.getResources() == null) {
                        continue;
                    }
                    for (org.apache.pdfbox.cos.COSName fontKey : page.getResources().getFontNames()) {
                        PDFont font = page.getResources().getFont(fontKey);
                        if (font instanceof PDType0Font) {
                            embeddedSeen = true;
                        }
                    }
                }
                String text = new PDFTextStripper().getText(document).trim();
                assertTrue(!text.isEmpty(), "rendered PDF carries no extractable text");
            }
            assertTrue(embeddedSeen, "no embedded TrueType font referenced by the pages");
        } finally {
            fontboxLogger.detachAppender("fontParseProbe");
            appender.stop();
            type1Logger.detachAppender("fallbackProbe");
            fallbackAppender.stop();
        }
    }
}
