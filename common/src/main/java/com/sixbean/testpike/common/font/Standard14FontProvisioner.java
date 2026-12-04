package com.sixbean.testpike.common.font;

import org.apache.pdfbox.pdmodel.font.CIDFontMapping;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.PDCIDSystemInfo;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.fontbox.FontBoxFont;
import org.apache.fontbox.ttf.TrueTypeFont;
import jakarta.annotation.PostConstruct;

/**
 * Deterministic provisioning for the two base-14 families that PDFBox 2.0
 * cannot load from its own resources: Symbol and ZapfDingbats.
 *
 * PDFBox resolves those names through the ambient system fonts; when they are
 * absent it substitutes whatever Liberation-class font the machine offers and
 * logs a fallback warning at every standard-14 font construction. This mapper
 * wraps the default mapper, answers exactly those two names from the Adobe AFM
 * metric files bundled inside the PDFBox artifact (see Standard14AfmFont), and
 * delegates everything else untouched. The two provisioned fonts are fixed
 * fields resolved once at construction, so the wrapper holds no growing state.
 *
 * Single source for every JVM that touches PDFs: hosts with a Spring context
 * declare it as an {@code @Import}ed bean so the {@code @PostConstruct} hook
 * installs it at startup (well before the first upload parse or render);
 * non-Spring entry points call the idempotent static {@link #install()} from
 * their own class initialization. PDFBox itself instantiates these two fonts
 * eagerly at startup from its PDF renderer, so waiting for a first render is
 * too late for the startup warning trail.
 */
public final class Standard14FontProvisioner implements FontMapper {

    private final FontMapper delegate;
    private final Standard14AfmFont symbol;
    private final Standard14AfmFont zapfDingbats;

    /** Spring-visible constructor; the installed instance delegates to the mapper current at install time. */
    public Standard14FontProvisioner() {
        this(FontMappers.instance());
    }

    private Standard14FontProvisioner(FontMapper delegate) {
        this.delegate = delegate;
        this.symbol = Standard14AfmFont.load("Symbol");
        this.zapfDingbats = Standard14AfmFont.load("ZapfDingbats");
    }

    /**
     * Installs the provisioning wrapper exactly once per JVM for callers
     * outside a Spring context. Must run before the first standard-14 font is
     * created; each owning entry point is responsible for that ordering.
     */
    public static synchronized void install() {
        FontMapper current = FontMappers.instance();
        if (current instanceof Standard14FontProvisioner) {
            return;
        }
        FontMappers.set(new Standard14FontProvisioner(current));
    }

    /**
     * Startup hook for Spring hosts: installs this very bean instance as the
     * JVM mapper unless provisioning already happened (static path first).
     */
    @PostConstruct
    public synchronized void provisionAtStartup() {
        if (FontMappers.instance() instanceof Standard14FontProvisioner) {
            return;
        }
        FontMappers.set(this);
    }

    @Override
    public FontMapping<FontBoxFont> getFontBoxFont(String baseFont, PDFontDescriptor fontDescriptor) {
        if ("Symbol".equals(baseFont) && symbol != null) {
            return new FontMapping<>(symbol, false);
        }
        if ("ZapfDingbats".equals(baseFont) && zapfDingbats != null) {
            return new FontMapping<>(zapfDingbats, false);
        }
        return delegate.getFontBoxFont(baseFont, fontDescriptor);
    }

    @Override
    public FontMapping<TrueTypeFont> getTrueTypeFont(String baseFont, PDFontDescriptor fontDescriptor) {
        return delegate.getTrueTypeFont(baseFont, fontDescriptor);
    }

    @Override
    public CIDFontMapping getCIDFont(String baseFont, PDFontDescriptor fontDescriptor,
                                     PDCIDSystemInfo cidSystemInfo) {
        return delegate.getCIDFont(baseFont, fontDescriptor, cidSystemInfo);
    }
}
