package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests for the upload format registry: catalog coverage, runtime
 * agreement (zero drift against the validators it absorbed) and anchor hygiene.
 */
class UploadFormatCatalogTest {

    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    @Test
    void catalogCoversEveryChannelExactly() {
        Set<UploadChannel> listed = new LinkedHashSet<>(UploadFormatCatalog.channels());
        assertEquals(Set.of(UploadChannel.values()), listed);
        assertEquals(14, UploadChannel.values().length);
    }

    @Test
    void everySpecDeclaresNonBlankAnchors() {
        for (UploadChannel channel : UploadChannel.values()) {
            UploadFormatSpec spec = UploadFormatCatalog.spec(channel);
            assertEquals(channel, spec.channel());
            assertFalse(spec.extensions().isEmpty(), channel + " accepts nothing");
            assertFalse(spec.sizeLimitAnchor().isBlank(), channel + " lacks a size anchor");
            assertFalse(spec.messageAnchor().isBlank(), channel + " lacks a message anchor");
        }
    }

    @Test
    void imageValidatorConsumesCatalogWithoutDrift() {
        UploadFormatSpec spec = UploadFormatCatalog.spec(UploadChannel.CHAT_IMAGE);
        assertEquals(".png / .jpg/.jpeg / .gif / .webp", spec.acceptHint());
        assertEquals("image/png", UploadFileTypes.validateAttachment("shot.png", null, PNG_BYTES));
        assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment("doc.pdf", null, "%PDF-1.4".getBytes(StandardCharsets.UTF_8)));
        // the hint set and the runtime accepted set must be the same source:
        // every catalog extension other than .png is known but sniffed as a
        // disguise against PNG bytes, so it never falls into the unsupported-format wording
        for (String ext : spec.extensions()) {
            if (".png".equals(ext)) {
                continue;
            }
            ServiceException refused = assertThrows(ServiceException.class, () ->
                    UploadFileTypes.validateAttachment("x" + ext, null, PNG_BYTES));
            assertTrue(refused.getMessage().contains("不符"),
                    ext + " unexpectedly hit the unsupported-format wording");
        }
    }

    @Test
    void docChainRowIsDerivedFromDocumentSingleSource() {
        Set<String> expected = new LinkedHashSet<>();
        for (String token : DocumentFileTypes.acceptedExtensionTokens()) {
            expected.add("." + token);
        }
        assertEquals(expected, UploadFormatCatalog.spec(UploadChannel.DOC_CHAIN).extensions());
        assertTrue(expected.contains(".docx"));
        assertTrue(expected.contains(".pptx"));
    }

    @Test
    void magicFamiliesMatchTheMimeTableForImageChannels() {
        for (UploadChannel channel : UploadFormatCatalog.magicCheckedChannels()) {
            UploadFormatSpec spec = UploadFormatCatalog.spec(channel);
            java.util.Set<String> expected = spec.extensionToMime().values().stream()
                    // OOXML doors sniff the shared ZIP container instead of
                    // per-part MIMEs (word/sheet parts are indistinguishable
                    // at the byte level; the door stores them verbatim).
                    .filter(v -> !v.startsWith("application/vnd.openxmlformats"))
                    .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
            if (spec.magicMimes().contains(UploadFormatCatalog.ZIP_MAGIC)) {
                expected.add(UploadFormatCatalog.ZIP_MAGIC);
            }
            assertEquals(expected, spec.magicMimes(), "channel " + channel);
        }
    }
}
