package com.sixbean.testpike.aiservice;

import com.sixbean.testpike.common.font.Standard14FontProvisioner;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the font-provisioning startup wiring of the AI service.
 *
 * The scanned-PDF transcription leg rasterizes PDF pages with PDFBox in this
 * JVM, and PDFBox resolves the base-14 Symbol/ZapfDingbats names against
 * ambient system fonts, warning on every construction where they are missing.
 * The common provisioner bean must therefore be imported by this application
 * as well, not only by core: the two services run in separate JVMs and a
 * wrapper installed in one is invisible to the other.
 */
class AiServiceFontProvisioningWiringTest {

    @Test
    void aiServiceApplicationImportsTheSharedFontProvisioner() {
        Import imported = AiserviceApplication.class.getAnnotation(Import.class);
        assertNotNull(imported, "AiserviceApplication lost its @Import list");
        assertTrue(Arrays.asList(imported.value()).contains(Standard14FontProvisioner.class),
                "AiserviceApplication must @Import the common base-14 font provisioner bean");
    }
}
