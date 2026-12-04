package com.sixbean.testpike.core.common.domain.component;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.sixbean.testpike.common.font.Standard14FontProvisioner;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayOutputStream;


public final class PdfHtmlRenderer {

    static {
        // Provision the base-14 names PDFBox cannot resolve from bundled
        // resources before its standard-14 singletons initialize; otherwise
        // each JVM logs a system-font fallback pair (Symbol, ZapfDingbats)
        // and the metric choice depends on the machine.
        Standard14FontProvisioner.install();
        try {
            // PDFBox resolves the base-14 singletons once per JVM inside
            // PDType1Font's own static initializer. Touching the class here
            // pins that resolution to the installed mapper instead of to
            // whichever unrelated caller loads it first.
            Class.forName("org.apache.pdfbox.pdmodel.font.PDType1Font");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("PDFBox standard-14 fonts missing from classpath", e);
        }
    }

    private PdfHtmlRenderer() {
    }

    
    public static byte[] render(String html) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useFont(() -> {
                try {
                    return new ClassPathResource("fonts/NotoSansSC.ttf").getInputStream();
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("bundled CJK font could not be loaded", e);
                }
            }, "Noto Sans SC");
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("PDF 渲染失败", e);
        }
    }
}
