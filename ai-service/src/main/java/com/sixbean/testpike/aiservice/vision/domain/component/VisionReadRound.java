package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputParser;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import com.sixbean.testpike.aiservice.doc.domain.component.VisionSummaryRenderer;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * One vision read round: book the ledger row, keep the exact picture beside its
 * input context, inline it into the face's prompt, send that to the configured
 * model, land the billed call log row and render the readable observation.
 * Every face that reads a single picture goes through here, so the read shape
 * exists once instead of once per face.
 *
 * <p>Sealing posture: a succeeded round seals itself; a round that produced no
 * readable text and a round that failed are handed back to the caller without a
 * seal, because the caller owns the user-facing degraded line and seals the row
 * with the reason it actually reports. A ledger write fault on success is
 * absorbed by {@link VisionRunRecorder} — it never discards an answer the user
 * already paid for.
 */
@Component
public class VisionReadRound {

    private final LlmFallbackChain llmFallbackChain;

    private final AiCallLogWriter aiCallLogWriter;

    private final VisionRunRecorder recorder;

    private final VisionMaterialArchive archive;

    @Autowired
    public VisionReadRound(LlmFallbackChain llmFallbackChain, AiCallLogWriter aiCallLogWriter,
                           VisionRunRecorder recorder, VisionMaterialArchive archive) {
        this.llmFallbackChain = llmFallbackChain;
        this.aiCallLogWriter = aiCallLogWriter;
        this.recorder = recorder;
        this.archive = archive;
    }

    /** Builds the face's prompt once the inlined picture data url is known. */
    @FunctionalInterface
    public interface PicturePrompt {

        List<ChatMessage> messages(String dataUrl);
    }

    /** Everything one round needs: the face, the target, the picture and its prompt. */
    public record Request(Feature feature, String targetType, String targetId, long projectId,
                          String model, String mime, byte[] image, PicturePrompt prompt,
                          String functionName, Map<String, Object> archiveContext,
                          String promptVersion) {

        /** Round whose head came from no published family version (built-in or legacy). */
        public Request(Feature feature, String targetType, String targetId, long projectId,
                       String model, String mime, byte[] image, PicturePrompt prompt,
                       String functionName, Map<String, Object> archiveContext) {
            this(feature, targetType, targetId, projectId, model, mime, image, prompt,
                    functionName, archiveContext, null);
        }
    }

    /** Result of one round; {@code runId} stays available on every branch for the caller's seal. */
    public record Outcome(long runId, String observation, Throwable failure, Integer latencyMs) {

        public boolean failed() {
            return failure != null;
        }

        public boolean empty() {
            return failure == null && (observation == null || observation.isEmpty());
        }
    }

    public Outcome read(Request request) {
        long runId = recorder.begin(request.feature().token(), request.targetType(),
                request.targetId(), VisionRunRecorder.digest(request.image()), request.model(),
                request.promptVersion());
        try {
            if (archive != null) {
                // The whole face input is kept, not only the picture: a later
                // re-run rebuilds the very same request from this row.
                archive.archiveForRun(runId, request.feature().token(), request.targetType(),
                        request.targetId(), mimeOf(request), request.image(),
                        request.archiveContext());
            }
            String dataUrl = "data:" + mimeOf(request) + ";base64,"
                    + Base64.getEncoder().encodeToString(request.image());
            LlmChatHandle handle = llmFallbackChain.chatHandle(
                    ChatCompletionRequest.of(request.model(), request.prompt().messages(dataUrl)),
                    request.projectId(), null);
            aiCallLogWriter.insert(request.projectId(), handle.result().provider(),
                    handle.result().model(), request.functionName(),
                    handle.result().promptTokens(), handle.result().completionTokens(),
                    handle.result().latencyMs());
            String observation = VisionSummaryRenderer.render(
                    VisionOutputParser.parse(handle.result().content(), request.feature()),
                    request.feature()).strip();
            Integer latency = VisionRunRecorder.latencyOf(handle);
            if (observation.isEmpty()) {
                return new Outcome(runId, observation, null, latency);
            }
            recorder.sealSucceeded(runId, null, handle.result().promptTokens(),
                    handle.result().completionTokens(), latency);
            return new Outcome(runId, observation, null, latency);
        } catch (RuntimeException failure) {
            return new Outcome(runId, null, failure, null);
        }
    }

    private static String mimeOf(Request request) {
        return request.mime() == null ? "image/png" : request.mime();
    }

    /**
     * Seal a round the caller refuses to use: a failed round keeps the provider
     * cause, an empty round keeps the named empty reason. Returns the reason the
     * caller shows, so both chat faces report a refusal the same way.
     */
    public String sealRefusal(Outcome round, String errorKey, String emptyReason) {
        if (round.failed()) {
            String reason = VisionRunRecorder.reasonOf(round.failure());
            recorder.sealFailed(round.runId(), errorKey, reason, null);
            return reason;
        }
        recorder.sealFailed(round.runId(), errorKey, emptyReason, round.latencyMs());
        return emptyReason;
    }

    /** Seal the refusal and throw the line the caller reports, cause chain kept on failure. */
    public void requireUsable(Outcome round, String errorKey, String emptyReason) {
        if (round.failed()) {
            throw new IllegalStateException(sealRefusal(round, errorKey, emptyReason), round.failure());
        }
        if (round.empty()) {
            throw new IllegalStateException(sealRefusal(round, errorKey, emptyReason));
        }
    }

    /**
     * Vision model name of the enabled catalogue row for the project; a
     * missing row refuses by appending the single-source guidance instead
     * of borrowing the text router to pretend vision (ZG batch, R92).
     */
    public static String requireModel(ProjectLlmRouter router, long projectId) {
        String model = router.visualModelName(projectId);
        if (model == null || model.isBlank()) {
            throw new IllegalStateException(ProjectLlmRouter.MISSING_VISUAL_ROW_MESSAGE);
        }
        return model;
    }
}
