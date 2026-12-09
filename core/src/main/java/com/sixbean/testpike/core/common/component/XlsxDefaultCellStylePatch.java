package com.sixbean.testpike.core.common.component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Patches xlsx bytes so the workbook styles part declares a named default cell style.
 * <p>
 * The streaming writer emits a minimal styles.xml without a {@code cellStyles} section.
 * Strict readers such as openpyxl treat the missing named style as a malformed workbook
 * and raise a "Workbook contains no default style" warning on every load. Injecting the
 * standard Normal style keeps the file spec-compliant and silences the warning without
 * changing any visible cell formatting.
 * <p>
 * Entries are read through the zip central directory (temp-file backed {@link ZipFile}):
 * streamed writers can leave zero sizes in local file headers, which a plain stream-based
 * reader rejects. The rebuild writes well-formed headers for every entry.
 */
public final class XlsxDefaultCellStylePatch {

    private static final String STYLES_ENTRY = "xl/styles.xml";
    private static final String DEFAULT_STYLE_SECTION =
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>";

    private XlsxDefaultCellStylePatch() {
    }

    /**
     * Rewrites the zip container, appending the default cellStyles section to xl/styles.xml.
     * Idempotent: workbooks that already declare cellStyles keep their original content.
     * The intermediate temp file is deleted before returning in all paths.
     */
    public static byte[] apply(byte[] xlsx) {
        Path tmp = null;
        try {
            tmp = Files.createTempFile("xlsx-style-patch", ".xlsx");
            Files.write(tmp, xlsx);
            ByteArrayOutputStream bout = new ByteArrayOutputStream(xlsx.length);
            try (ZipFile zin = new ZipFile(tmp.toFile()); ZipOutputStream zout = new ZipOutputStream(bout)) {
                Enumeration<? extends ZipEntry> entries = zin.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    byte[] data;
                    try (var in = zin.getInputStream(entry)) {
                        data = in.readAllBytes();
                    }
                    if (STYLES_ENTRY.equals(entry.getName()) && !containsCellStyles(data)) {
                        String xml = new String(data, StandardCharsets.UTF_8);
                        data = xml.replace("</styleSheet>", DEFAULT_STYLE_SECTION + "</styleSheet>")
                                .getBytes(StandardCharsets.UTF_8);
                    }
                    zout.putNextEntry(new ZipEntry(entry.getName()));
                    zout.write(data);
                    zout.closeEntry();
                }
            }
            return bout.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to patch xlsx default cell style", ex);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    tmp.toFile().delete();
                }
            }
        }
    }

    private static boolean containsCellStyles(byte[] data) {
        return new String(data, StandardCharsets.UTF_8).contains("<cellStyles");
    }
}
