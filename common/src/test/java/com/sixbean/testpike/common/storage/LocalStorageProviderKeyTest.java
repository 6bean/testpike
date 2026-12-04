package com.sixbean.testpike.common.storage;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Local storage refusals carry the localizable key so the UI can render them. */
class LocalStorageProviderKeyTest {

    @Test
    void blankRootCarriesRootUnconfiguredKey() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> new LocalStorageProvider("  ", "https://files.example.com", "secret"));

        assertEquals("storage.local.root_unconfigured", error.getMessageKey());
        assertEquals(0, error.getParams().length);
    }

    @Test
    void blankSigningSecretCarriesSecretMissingKey() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> new LocalStorageProvider("/tmp/tp-local", "https://files.example.com", ""));

        assertEquals("storage.local.sign_secret_missing", error.getMessageKey());
        assertEquals(0, error.getParams().length);
    }
}
