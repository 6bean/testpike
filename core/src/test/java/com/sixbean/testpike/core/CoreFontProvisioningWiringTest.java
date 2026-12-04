package com.sixbean.testpike.core;

import com.sixbean.testpike.common.font.Standard14FontProvisioner;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the font-provisioning startup wiring of the core service.
 *
 * PDFBox warns once per base-14 name it cannot resolve whenever a service
 * constructs such a font (PDF text extraction on upload included, not only
 * report rendering), so provisioning must be installed at context startup via
 * the shared common bean, not lazily from one renderer entry point. This
 * contract keeps the wiring visible: dropping the @Import would silently
 * re-open the startup warning trail.
 */
class CoreFontProvisioningWiringTest {

    @Test
    void coreApplicationImportsTheSharedFontProvisioner() {
        Import imported = CoreApplication.class.getAnnotation(Import.class);
        assertNotNull(imported, "CoreApplication lost its @Import list");
        assertTrue(Arrays.asList(imported.value()).contains(Standard14FontProvisioner.class),
                "CoreApplication must @Import the common base-14 font provisioner bean");
    }
}
