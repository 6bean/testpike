package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Refusals of the browser kernel resolver carry the localizable key and its positional values. */
class BrowserKernelSupportKeyTest {

    @Test
    void unsupportedBrowserRefusalCarriesTheKeyAndRequestedName() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> BrowserKernelSupport.resolve("opera", null));

        assertEquals("executor.browser.unsupported", error.getMessageKey());
        assertEquals(1, error.getParams().length);
        assertEquals("opera", error.getParams()[0]);
    }
}
