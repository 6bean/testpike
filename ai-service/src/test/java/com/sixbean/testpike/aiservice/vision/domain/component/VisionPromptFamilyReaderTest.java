package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VisionPromptFamilyReaderTest {

    private static final String BUILTIN = "builtin face contract text";

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private final VisionPromptFamilyReader reader = new VisionPromptFamilyReader(coreGateway);

    private static final Supplier<String> LEGACY = () -> "legacy directive head";

    @Test
    void publishedFamilyHeadWinsOverLegacyRouteAndCarriesItsVersion() {
        when(coreGateway.promptTemplateLatestByStatus("visual-locate-directives", "vision", 2))
                .thenReturn(new CoreGateway.PromptTemplateBrief(42L, "visual-locate-directives",
                        "vision", 3, "family face contract text", 2));

        VisionPromptFamilyReader.ResolvedFamily resolved =
                reader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE, BUILTIN, LEGACY);

        assertTrue(resolved.head().contains("family face contract text"),
                "published family content must be the head actually sent");
        assertTrue(resolved.head().contains(BehaviorKernelAssembly.KERNEL_CLAUSE),
                "the shared invariant clause rides every assembled head");
        assertEquals("3", resolved.promptVersion());
        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, resolved.source());
    }

    @Test
    void absentFamilyFallsBackToTheLegacyDirectiveHead() {
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenReturn(null);

        VisionPromptFamilyReader.ResolvedFamily resolved =
                reader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE, BUILTIN, LEGACY);

        assertEquals("legacy directive head", resolved.head());
        assertNull(resolved.promptVersion(), "a legacy head carries no family version to pin");
        assertEquals(VisionPromptFamilyReader.SOURCE_LEGACY, resolved.source());
    }

    @Test
    void absentFamilyAndLegacyFallsBackToTheBuiltinContract() {
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenReturn(null);

        VisionPromptFamilyReader.ResolvedFamily resolved =
                reader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE, BUILTIN, null);

        assertTrue(resolved.head().contains(BUILTIN));
        assertTrue(resolved.head().contains(BehaviorKernelAssembly.KERNEL_CLAUSE));
        assertNull(resolved.promptVersion());
        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, resolved.source());
    }

    @Test
    void familyReadFaultKeepsTheBuiltinContractInsteadOfFailingTheFace() {
        when(coreGateway.promptTemplateLatestByStatus(anyString(), anyString(), anyInt()))
                .thenThrow(new RuntimeException("core gateway unreachable"));

        VisionPromptFamilyReader.ResolvedFamily resolved =
                reader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE, BUILTIN, null);

        assertTrue(resolved.head().contains(BUILTIN));
        assertFalse(resolved.head().isBlank());
        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, resolved.source());
    }

    @Test
    void closedFamilyReadPerformsNoTemplateLookup() {
        VisionPromptFamilyReader.ResolvedFamily resolved =
                reader.resolve(VisionOutputSchema.Feature.VISUAL_LOCATE, BUILTIN, null, false);

        org.mockito.Mockito.verifyNoInteractions(coreGateway);
        assertTrue(resolved.head().contains(BUILTIN));
        assertNull(resolved.promptVersion());
        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, resolved.source());
    }

    @Test
    void familyNameFollowsTheFaceToken() {
        assertEquals("visual-locate-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.VISUAL_LOCATE));
        assertEquals("failure-attribution-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.FAILURE_ATTRIBUTION));
    }
}
