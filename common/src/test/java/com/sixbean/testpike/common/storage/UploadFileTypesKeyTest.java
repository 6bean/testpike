package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Attachment refusals carry the localizable key and their positional values. */
class UploadFileTypesKeyTest {

    @Test
    void emptyAttachmentCarriesKey() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment(
                        UploadChannel.CHAT_IMAGE, "a.png", "image/png", new byte[0]));

        assertEquals("upload.attach.empty", error.getMessageKey());
        assertEquals(0, error.getParams().length);
    }

    @Test
    void unsupportedExtensionCarriesKeyAndAcceptHint() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> UploadFileTypes.validateAttachment(
                        UploadChannel.CHAT_IMAGE, "a.txt", "text/plain",
                        "plain text".getBytes(StandardCharsets.UTF_8)));

        assertEquals("upload.attach.format_unsupported", error.getMessageKey());
        assertEquals(1, error.getParams().length);
    }
}
