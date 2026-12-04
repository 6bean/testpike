package com.sixbean.testpike.common.font;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.apache.fontbox.FontBoxFont;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the base-14 provisioning contract at its single source.
 *
 * PDFBox resolves Symbol and ZapfDingbats against ambient system fonts and
 * logs one "Using fallback font" warning wherever it cannot find them, so the
 * substitution depends on the machine instead of the artifact. The provisioner
 * must answer both names from the AFM metrics bundled inside PDFBox itself,
 * deterministically and warning-free.
 *
 * The first test is the positive control that keeps the rest honest: it
 * probes a fresh default PDFBox mapper (never the installed wrapper) and
 * asserts the unresolved fallback really happens on machines without these
 * system fonts. Without that anchor an empty warning list would be a vacuous
 * pass, and a machine that ships the fonts will flip the control red instead
 * of silently agreeing that provisioning works.
 */
class Standard14FontProvisionerTest {

    /**
     * A fresh, never-wrapped default mapper. FontMapperImpl is package-private
     * in PDFBox 2.0, so the positive control and the reset path reach it by
     * reflection — test-only usage, the production contract stays public API.
     */
    private static FontMapper freshDefaultMapper() {
        try {
            Class<?> impl = Class.forName("org.apache.pdfbox.pdmodel.font.FontMapperImpl");
            java.lang.reflect.Constructor<?> ctor = impl.getDeclaredConstructor();
            ctor.setAccessible(true);
            return (FontMapper) ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("PDFBox default mapper not constructible", e);
        }
    }

    @Test
    void defaultMapperFallsBackForTheTwoProvisionedNames() throws java.io.IOException {
        // A standalone default mapper: proves the environment really lacks
        // the two system fonts the provisioner compensates for.
        FontMapper defaultMapper = freshDefaultMapper();
        assertTrue(defaultMapper.getFontBoxFont("Symbol", null).isFallback(),
                "positive control red: machine ships a real Symbol font, provisioning is a no-op here");
        assertTrue(defaultMapper.getFontBoxFont("ZapfDingbats", null).isFallback(),
                "positive control red: machine ships a real ZapfDingbats font, provisioning is a no-op here");
    }

    @Test
    void installedProvisionerServesBothNamesWithoutFallbackAndIsIdempotent() throws java.io.IOException {
        Standard14FontProvisioner.install();
        assertTrue(FontMappers.instance() instanceof Standard14FontProvisioner,
                "provisioner not installed after install()");
        FontMapping<FontBoxFont> symbol = FontMappers.instance().getFontBoxFont("Symbol", null);
        assertFalse(symbol.isFallback(), "Symbol resolved through the fallback path");
        assertEquals("Symbol", symbol.getFont().getName());
        FontMapping<FontBoxFont> dingbats = FontMappers.instance().getFontBoxFont("ZapfDingbats", null);
        assertFalse(dingbats.isFallback(), "ZapfDingbats resolved through the fallback path");
        assertEquals("ZapfDingbats", dingbats.getFont().getName());
        Object first = FontMappers.instance();
        Standard14FontProvisioner.install();
        assertSame(first, FontMappers.instance(), "second install replaced the mapper instead of short-circuiting");
    }

    @Test
    void startupHookInstallsThisBeanInstanceAsTheJvmMapper() {
        // The Spring bean path: a freshly constructed bean installs itself,
        // not a second wrapper, so the bean and the active mapper are one.
        FontMappers.set(freshDefaultMapper());
        Standard14FontProvisioner bean = new Standard14FontProvisioner();
        bean.provisionAtStartup();
        assertSame(bean, FontMappers.instance(),
                "startup hook did not install the bean instance itself");
        bean.provisionAtStartup();
        assertSame(bean, FontMappers.instance(), "second hook call changed the mapper");
    }

    @Test
    void loadingStandard14FontResourcesLogsNoFallbackWarning() throws Exception {
        Standard14FontProvisioner.install();
        // Engine-level signature: a minimal document carrying a base-14 font
        // resource (as uploads and generated PDFs do). Resolving that font
        // goes through the mapper per construction (COS dictionary path), so
        // the capture window is independent of class-initialization order.
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            COSDictionary symbolDict = new COSDictionary();
            symbolDict.setItem(COSName.TYPE, COSName.FONT);
            symbolDict.setItem(COSName.SUBTYPE, COSName.TYPE1);
            symbolDict.setItem(COSName.BASE_FONT, COSName.getPDFName("Symbol"));
            COSDictionary fontRes = new COSDictionary();
            fontRes.setItem(COSName.getPDFName("F1"), symbolDict);
            COSDictionary resDict = new COSDictionary();
            resDict.setItem(COSName.FONT, fontRes);
            PDPage page = new PDPage();
            page.setResources(new PDResources(resDict));
            document.addPage(page);
            document.save(out);
        }

        Logger type1Logger = (Logger) LoggerFactory.getLogger("org.apache.pdfbox.pdmodel.font.PDType1Font");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setName("base14FallbackProbe");
        appender.start();
        type1Logger.addAppender(appender);
        try (PDDocument loaded = PDDocument.load(new ByteArrayInputStream(out.toByteArray()))) {
            PDFont font = loaded.getPage(0).getResources().getFont(COSName.getPDFName("F1"));
            assertEquals("Symbol", font.getName(), "provisioned font was not served to the document");
        } finally {
            type1Logger.detachAppender(appender);
        }
        List<String> warnings = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            if (event.getLevel().isGreaterOrEqual(Level.WARN)) {
                warnings.add(event.getFormattedMessage());
            }
        }
        assertTrue(warnings.isEmpty(), "engine-level base-14 fallback warnings: " + warnings);
    }
}
