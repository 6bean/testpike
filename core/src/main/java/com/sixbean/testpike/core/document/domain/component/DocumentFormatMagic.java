package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.storage.DocumentFileTypes;

import java.util.Map;
import java.util.Set;

/**
 * Magic-number gate for OOXML package types. A renamed Word 97-2003
 * file and a text file wearing a .docx extension both fail here before any
 * row is written, with the three-element refusal (file name, real cause,
 * literal repair path) instead of an opaque parse stack later.
 */
public final class DocumentFormatMagic {

    private static final Map<String, String[]> PACKAGE_GUIDANCE = Map.of(
            DocumentFileTypes.TYPE_DOCX, new String[] {"Word 97-2003", ".docx"},
            DocumentFileTypes.TYPE_XLSX, new String[] {"Excel 97-2003", ".xlsx"},
            DocumentFileTypes.TYPE_PPTX, new String[] {"PowerPoint 97-2003", ".pptx"});

    private static final Set<String> PACKAGE_TYPES = PACKAGE_GUIDANCE.keySet();

    private static final byte[] OLE2_HEADER = {
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    private DocumentFormatMagic() {
    }

    /** Refuses bytes that do not match the declared OOXML package type. */
    public static void assertPackageMatches(String fileType, byte[] content, String filename) {
        if (DocumentFileTypes.isImage(fileType)) {
            assertImageMagic(fileType, content, filename);
            return;
        }
        if (!PACKAGE_TYPES.contains(fileType)) {
            return;
        }
        String[] guidance = PACKAGE_GUIDANCE.get(fileType);
        if (startsWith(content, OLE2_HEADER)) {
            throw DocumentFormatRefusals.legacyPackage(filename, guidance[0], guidance[1]);
        }
        if (content == null || content.length < 4 || content[0] != 'P' || content[1] != 'K') {
            throw DocumentFormatRefusals.packageMismatch(filename, guidance[1]);
        }
    }

    /** Image signature gate: a renamed text or office file cannot ride a .png. */
    private static void assertImageMagic(String fileType, byte[] content, String filename) {
        boolean ok = switch (fileType) {
            case DocumentFileTypes.TYPE_PNG -> startsWith(content,
                    new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
            case DocumentFileTypes.TYPE_JPEG -> startsWith(content,
                    new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
            case DocumentFileTypes.TYPE_GIF -> startsWith(content, "GIF8".getBytes(
                    java.nio.charset.StandardCharsets.US_ASCII));
            case DocumentFileTypes.TYPE_BMP -> startsWith(content,
                    new byte[] {'B', 'M'});
            case DocumentFileTypes.TYPE_WEBP -> startsWith(content,
                    "RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                    && content != null && content.length >= 12
                    && content[8] == 'W' && content[9] == 'E'
                    && content[10] == 'B' && content[11] == 'P';
            default -> true;
        };
        if (!ok) {
            throw DocumentFormatRefusals.imageMismatch(filename, fileType);
        }
    }

    private static boolean startsWith(byte[] content, byte[] header) {
        if (content == null || content.length < header.length) {
            return false;
        }
        for (int i = 0; i < header.length; i++) {
            if (content[i] != header[i]) {
                return false;
            }
        }
        return true;
    }
}
