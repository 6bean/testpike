package com.sixbean.testpike.aiservice.vision.domain.component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/**
 * One vision analysis run: the bookkeeping shape shared by the ledger store and
 * its consumers. Every run books the face, the target object, the digest of the
 * input material, the prompt version and the model, so a later run can answer
 * "was this the same input, and which prompt produced the previous answer".
 *
 * <p>The digest is computed from the material bytes only, never from the
 * prompt, because prompt revisions must reuse the old answer for comparison.
 */
public final class VisionRunLedger {

    /** A run that has started and not reached a terminal state. */
    public static final String STATUS_RUNNING = "running";

    /** A run whose output was booked. */
    public static final String STATUS_SUCCEEDED = "succeeded";

    /** A run that the model or parser failed. */
    public static final String STATUS_FAILED = "failed";

    /** A run refused before dispatch (no material, guard, unknown face). */
    public static final String STATUS_REFUSED = "refused";

    private VisionRunLedger() {
    }

    /** Digest of the input material; an identical picture yields an identical digest. */
    public static String digest(byte[] material) {
        if (material == null) {
            return null;
        }
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(material));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable; consequence=vision ledger cannot dedupe input", e);
        }
    }

    /** Digest of text material (already-rendered text, no bytes at hand). */
    public static String digestText(String material) {
        return material == null ? null : digest(material.getBytes(StandardCharsets.UTF_8));
    }

    /** True when the two digests denote the same input; a missing digest never matches. */
    public static boolean sameInput(String left, String right) {
        return left != null && !left.isBlank() && left.equals(right);
    }

    /** Terminal state check used by guards that refuse to re-run a live row. */
    public static boolean terminal(String status) {
        return STATUS_SUCCEEDED.equals(status) || STATUS_FAILED.equals(status) || STATUS_REFUSED.equals(status);
    }

    /**
     * One ledger row.
     *
     * @param id            ledger row id
     * @param feature       face token (see VisionFeatureRegistry)
     * @param targetType    business object kind
     * @param targetId      business object id
     * @param inputDigest   digest of the input material
     * @param promptVersion prompt template version pinned for the run
     * @param model         model name reported by the provider
     * @param status        one of the STATUS_* tokens
     * @param outputJson    structured answer, null until the run finishes
     * @param errorKey      refusal/failure reason key, null on success
     * @param errorText     provider or parser message, null on success
     * @param promptTokens  billed prompt tokens, null when unknown
     * @param completionTokens billed completion tokens, null when unknown
     * @param durationMs    wall clock of the run, null while running
     * @param createdAt     start time
     * @param finishedAt    terminal time, null while running
     */
    public record Entry(long id, String feature, String targetType, String targetId,
                        String inputDigest, String promptVersion, String model,
                        String status, String outputJson, String errorKey, String errorText,
                        Integer promptTokens, Integer completionTokens, Integer durationMs,
                        Instant createdAt, Instant finishedAt) {
    }
}
