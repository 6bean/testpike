package com.sixbean.testpike.core.common.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Zip package refusals carry a stable message key so the UI can render the
 * sentence in the reader's language; the readable message stays the fallback
 * for CLI callers and logs.
 */
class ZipPackRefusalMessageKeyTest {

    private static byte[] zipWithEntries(int entryCount) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            for (int i = 0; i < entryCount; i++) {
                zos.putNextEntry(new ZipEntry("entry-" + i + ".md"));
                zos.write('x');
                zos.closeEntry();
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return bos.toByteArray();
    }

    @Test
    void tooManyEntriesCarriesMessageKeyAndLimit() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ZipPackSupport.readEntries(zipWithEntries(ZipPackSupport.ZIP_MAX_ENTRIES + 1)));

        assertEquals("zip.tooManyEntries", ex.getMessageKey());
        assertEquals(ZipPackSupport.ZIP_MAX_ENTRIES, ex.getParams()[0]);
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains(String.valueOf(ZipPackSupport.ZIP_MAX_ENTRIES)), ex.getMessage());
    }

    @Test
    void oversizedExpansionCarriesMessageKeyAndLimitInMegabytes() {
        long limitMb = ZipPackSupport.ZIP_MAX_UNCOMPRESSED / (1024 * 1024);
        byte[] chunk = new byte[1024 * 1024];
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("big.md"));
            for (long i = 0; i <= limitMb + 1; i++) {
                zos.write(chunk);
            }
            zos.closeEntry();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        byte[] oversized = bos.toByteArray();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> ZipPackSupport.readEntries(oversized));

        assertEquals("zip.tooLarge", ex.getMessageKey());
        assertEquals(limitMb, ex.getParams()[0]);
        assertTrue(ex.getMessage().contains(String.valueOf(limitMb)), ex.getMessage());
    }

    /** Local file header claiming one deflated entry whose payload is not a valid deflate stream. */
    private static byte[] corruptArchive() {
        byte[] header = {
                0x50, 0x4b, 0x03, 0x04, 0x14, 0x00, 0x08, 0x00, 0x08, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0x05, 0x00, 0x00, 0x00, 0x05, 0x00, 0x00, 0x00,
                0x04, 0x00, 0x00, 0x00,
                'a', '.', 'm', 'd',
                (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff
        };
        return header;
    }

    @Test
    void malformedArchiveCarriesMessageKey() {
        byte[] corrupt = corruptArchive();

        ServiceException ex = assertThrows(ServiceException.class,
                () -> ZipPackSupport.readEntries(corrupt));

        assertEquals("zip.notValid", ex.getMessageKey());
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
    }
}
