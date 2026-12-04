package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Booking seam between an analysis run and the vision ledger.
 *
 * <p>One begin/seal pair serves every face, so a face cannot book a row one way
 * and seal it another. The ledger observes a run; it never gates it: a refused
 * booking answers {@link #NO_ROW} and the caller keeps analysing with its own
 * fallback path, and a ledger write fault on sealing is absorbed instead of
 * discarding an answer the user already paid for.
 */
@Component
public class VisionRunRecorder {

    /** Booking token meaning no ledger row was booked. */
    public static final long NO_ROW = 0L;

    private final VisionRunService service;

    public VisionRunRecorder(VisionRunService service) {
        this.service = service;
    }

    /**
     * Book a ledger row for one face and target. Answers the row id, or
     * {@link #NO_ROW} when the ledger refused (a live run on the same target,
     * a missing target id) — the analysis still proceeds in that case.
     */
    public long begin(String feature, String targetType, String targetId,
                      String inputDigest, String model) {
        return begin(feature, targetType, targetId, inputDigest, model, null);
    }

    /**
     * Book a ledger row and pin the prompt-template version the face sent, so a
     * stored run always says which family version produced its answer. A face
     * that had to fall back to a built-in contract passes {@code null}: the row
     * then records no version instead of naming one it did not use.
     */
    public long begin(String feature, String targetType, String targetId,
                      String inputDigest, String model, String promptVersion) {
        try {
            VisionRunView view = service.open(new VisionRunOpenRequest(feature, targetType,
                    targetId, inputDigest, promptVersion, model));
            return view == null || view.refused() ? NO_ROW : view.id();
        } catch (RuntimeException bookingFault) {
            return NO_ROW;
        }
    }

    /** Seal a running row as succeeded with the structured answer and billed numbers. */
    public void sealSucceeded(long runId, String outputJson, Integer promptTokens,
                              Integer completionTokens, Integer durationMs) {
        seal(runId, new VisionRunFinishRequest(VisionRunLedger.STATUS_SUCCEEDED, outputJson,
                null, null, promptTokens, completionTokens, durationMs));
    }

    /** Seal a running row as failed, naming the reason key and the provider message. */
    public void sealFailed(long runId, String errorKey, String errorText, Integer durationMs) {
        seal(runId, new VisionRunFinishRequest(VisionRunLedger.STATUS_FAILED, null,
                errorKey, errorText, null, null, durationMs));
    }

    /** Digest of the exact material the model saw; the ledger's same-input lookup reads it. */
    public static String digest(byte[] material) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(material == null ? new byte[0] : material));
        } catch (NoSuchAlgorithmException unsupported) {
            throw new IllegalStateException("SHA-256 is unavailable in this runtime", unsupported);
        }
    }

    /**
     * Digest of the picture behind an inline base64 payload. The decoded bytes
     * are the material the model saw; a payload that cannot be decoded is
     * hashed as its text form, so the booking still names what was sent.
     */
    public static String digestBase64(String inlinePayload) {
        if (inlinePayload == null || inlinePayload.isBlank()) {
            return digest(new byte[0]);
        }
        try {
            return digest(java.util.Base64.getMimeDecoder().decode(inlinePayload));
        } catch (IllegalArgumentException undecodable) {
            return digest(inlinePayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /**
     * Billed duration in the sealed row: the provider latency clamped into the
     * column's range, so a stalled call cannot overflow the ledger.
     */
    public static Integer latencyOf(com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle handle) {
        long latency = handle.result().latencyMs();
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, latency));
    }

    /** Named reason for a failed leg: the provider message, or the fault type when none. */
    public static String reasonOf(Throwable fault) {
        return fault == null ? null
                : fault.getMessage() == null ? fault.getClass().getSimpleName() : fault.getMessage();
    }

    private void seal(long runId, VisionRunFinishRequest request) {
        if (runId == NO_ROW) {
            return;
        }
        try {
            service.finish(runId, request);
        } catch (RuntimeException ledgerFault) {
            // The ledger is a side channel: its write fault must not discard the answer.
        }
    }
}
