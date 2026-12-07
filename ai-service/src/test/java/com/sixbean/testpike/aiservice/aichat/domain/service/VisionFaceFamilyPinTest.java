package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.aichat.domain.component.ChatUserImagePromptTemplate;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScenePromptTemplate;
import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionReadRound;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.sixbean.testpike.aiservice.vision.domain.component.VisionSeedSqlBodies.dollarQuotedBodies;

/**
 * Family wiring proof for the two dialog picture-reading faces: each one reads
 * its own published vision family when the face's template route is open, and
 * reports the version it used so the run ledger can pin it. A closed route
 * reads no family at all, and the seed rows carry the built-in contract
 * verbatim so an upgraded install sends exactly what it sent before.
 */
class VisionFaceFamilyPinTest {

    private static final Path SEED_MIGRATION =
            Path.of("..", "db", "migration", "V825__vision_prompt_family_dialog_faces.sql");

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final ProjectLlmRouter llmRouter = mock(ProjectLlmRouter.class);

    private final VisionPromptFamilyReader reader = new VisionPromptFamilyReader(coreGateway);

    private ChatUserImageResolver userImageResolver() {
        return new ChatUserImageResolver(coreGateway, new ChatUserImagePromptTemplate(),
                mock(FailureScreenshotBytesFetcher.class), null, null,
                mock(VisionRunRecorder.class), mock(VisionReadRound.class), reader, llmRouter);
    }

    private FailureScreenshotResolver failureSceneResolver() {
        return new FailureScreenshotResolver(coreGateway, new FailureScenePromptTemplate(),
                mock(FailureScreenshotBytesFetcher.class), null, mock(VisionRunRecorder.class),
                mock(VisionReadRound.class), reader, llmRouter);
    }

    @Test
    void userImageFaceReadsItsOwnFamilyAndCarriesItsVersion() {
        when(coreGateway.getSysConfig(ChatUserImageResolver.KEY_DIRECTIVES_ENABLED)).thenReturn("1");
        when(coreGateway.promptTemplateLatestByStatus("user-image-directives", "vision", 2))
                .thenReturn(familyRow("user-image-directives", 7, "family wording for user images"));

        VisionPromptFamilyReader.ResolvedFamily head = userImageResolver().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, head.source());
        assertEquals("7", head.promptVersion(), "the ledger must pin the family version sent");
        assertTrue(head.head().contains("family wording for user images"), head.head());
        assertFalse(head.head().contains(ChatUserImagePromptTemplate.SYSTEM.strip()),
                "a published family replaces the built-in contract");
    }

    @Test
    void userImageClosedRouteReadsNoFamilyAndPinsNoVersion() {
        when(coreGateway.getSysConfig(ChatUserImageResolver.KEY_DIRECTIVES_ENABLED)).thenReturn("0");

        VisionPromptFamilyReader.ResolvedFamily head = userImageResolver().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, head.source());
        assertEquals(null, head.promptVersion(),
                "a built-in head must not name a family version it did not use");
        assertTrue(head.head().contains(ChatUserImagePromptTemplate.SYSTEM.strip()));
        verify(coreGateway, never())
                .promptTemplateLatestByStatus("user-image-directives", "vision", 2);
    }

    @Test
    void failureScreenshotFaceReadsItsOwnFamilyAndCarriesItsVersion() {
        when(coreGateway.getSysConfig(FailureScreenshotResolver.KEY_DIRECTIVES_ENABLED))
                .thenReturn("1");
        when(coreGateway.promptTemplateLatestByStatus("failure-screenshot-directives", "vision", 2))
                .thenReturn(familyRow("failure-screenshot-directives", 3,
                        "family wording for failure scenes"));

        VisionPromptFamilyReader.ResolvedFamily head = failureSceneResolver().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, head.source());
        assertEquals("3", head.promptVersion());
        assertTrue(head.head().contains("family wording for failure scenes"), head.head());
    }

    @Test
    void failureScreenshotSeamWithoutReaderKeepsTheLegacyRoute() {
        when(coreGateway.getSysConfig(FailureScreenshotResolver.KEY_DIRECTIVES_ENABLED))
                .thenReturn("0");
        FailureScreenshotResolver seam = new FailureScreenshotResolver(coreGateway,
                mock(com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain.class),
                mock(com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter.class),
                new FailureScenePromptTemplate(), mock(FailureScreenshotBytesFetcher.class),
                mock(VisionRunRecorder.class), llmRouter);

        VisionPromptFamilyReader.ResolvedFamily head = seam.resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, head.source());
        assertEquals(null, head.promptVersion());
        verify(coreGateway, never())
                .promptTemplateLatestByStatus("failure-screenshot-directives", "vision", 2);
    }

    @Test
    void seedRowsCarryBothBuiltinContractsVerbatim() throws IOException {
        String sql = Files.readString(SEED_MIGRATION);
        List<String> bodies = dollarQuotedBodies(sql);

        assertEquals(2, bodies.size(), "one published row per dialog face");
        assertEquals(ChatUserImagePromptTemplate.SYSTEM, bodies.get(0),
                "the user-image family must carry the built-in contract verbatim");
        assertEquals(FailureScenePromptTemplate.SYSTEM, bodies.get(1),
                "the failure-screenshot family must carry the built-in contract verbatim");
        assertTrue(sql.contains("'user-image-directives', 'vision', 1"), sql);
        assertTrue(sql.contains("'failure-screenshot-directives', 'vision', 1"), sql);
        assertEquals(VisionOutputSchema.Feature.USER_IMAGE.token() + "-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.USER_IMAGE));
        assertEquals(VisionOutputSchema.Feature.FAILURE_SCREENSHOT.token() + "-directives",
                VisionPromptFamilyReader.familyName(VisionOutputSchema.Feature.FAILURE_SCREENSHOT));
    }

    private static CoreGateway.PromptTemplateBrief familyRow(String name, int version, String content) {
        return new CoreGateway.PromptTemplateBrief(1L, name, "vision", version, content, 2);
    }
}
