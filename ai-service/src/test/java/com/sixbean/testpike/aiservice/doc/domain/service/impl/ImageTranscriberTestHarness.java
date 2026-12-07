package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.aichat.domain.component.FailureScreenshotBytesFetcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.ocr.domain.service.OcrTextFallbackReader;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionMaterialArchive;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Shared L2 base for the image-transcription domain: fake transport seams
 * (core door, storage fetch, provider chain, event store) wrapped around the
 * REAL {@link DocumentImageTranscriberImpl}. Both the verbatim document leg
 * and the embedded-asset summary leg extend this one wiring — the seam
 * construction and the hot-key table are spelled once (R40), so a seam added
 * to the transcriber cannot be faked differently between the two suites.
 * A fresh instance accompanies every test method (JUnit per-method instances),
 * keeping runs independent.
 */
class ImageTranscriberTestHarness {

    protected final CoreGateway coreGateway;
    protected final FailureScreenshotBytesFetcher bytesFetcher;
    protected final LlmFallbackChain llmFallbackChain;
    protected final AiCallLogWriter aiCallLogWriter;
    protected final OcrTextFallbackReader ocrFallbackReader;
    protected final TaskProcessEventStore store;
    protected final VisionRunService visionRunService;
    protected final VisionRunRecorder visionRunRecorder;
    protected final VisionMaterialArchive visionMaterialArchive;
    protected final ProjectLlmRouter llmRouter = mock(ProjectLlmRouter.class);

    /** Catalogue-sourced model name stubbed for every vision leg. */
    protected void llmRouterModel(String model) {
        when(llmRouter.visualModelName(anyLong())).thenReturn(model);
    }
    protected final DocumentImageTranscriberImpl transcriber;

    /** Live sys-config table consulted by every hot-key read in the impl. */
    protected final Map<String, String> config = new HashMap<>();

    ImageTranscriberTestHarness() {
        coreGateway = mock(CoreGateway.class);
        bytesFetcher = mock(FailureScreenshotBytesFetcher.class);
        llmFallbackChain = mock(LlmFallbackChain.class);
        aiCallLogWriter = mock(AiCallLogWriter.class);
        ocrFallbackReader = mock(OcrTextFallbackReader.class);
        store = mock(TaskProcessEventStore.class);
        visionRunService = mock(VisionRunService.class);
        visionRunRecorder = new VisionRunRecorder(visionRunService);
        visionMaterialArchive = mock(VisionMaterialArchive.class);
        transcriber = new DocumentImageTranscriberImpl(coreGateway, bytesFetcher,
                llmFallbackChain, aiCallLogWriter, ocrFallbackReader, store, visionRunRecorder,
                visionMaterialArchive, new VisionPromptFamilyReader(coreGateway), llmRouter);
        when(coreGateway.getSysConfig(anyString()))
                .thenAnswer(call -> config.get(call.getArgument(0)));
        config.put("ai.vision.enabled", "1");
        llmRouterModel("vision-x");
        config.put("ai.doc.image.max-mb", "10");
        config.put("ai.doc.image.downscale-max-px", "4096");
    }

    /** A tiny real png so downscale/mime paths see genuine magic bytes. */
    protected static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
