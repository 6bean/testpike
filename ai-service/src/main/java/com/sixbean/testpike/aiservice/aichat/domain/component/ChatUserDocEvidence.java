package com.sixbean.testpike.aiservice.aichat.domain.component;

/**
 * Outcome of the dialog document-attachment assembly (chat document channel). Three shapes on purpose, mirroring {@link ChatUserImageEvidence}
 * so the orchestrator seam keeps one branch per leg without sharing the
 * record (images carry staging tokens, documents never do):
 * <ul>
 * <li>{@link #NONE} — nothing to try (no documents on the question): the
 * turn runs the exact pre-channel prompt shape, zero door reads;</li>
 * <li>{@link #absent} — documents present but nothing became material
 * (switch closed, every read leg failed): ONE honest state sentence names
 * why, the text-only answer still runs (never a silent skip once the user
 * attached files);</li>
 * <li>{@link #attached} — at least one body was inlined into the bounded
 * {@code <doc_upload>} card; a mixed outcome names the unread documents
 * inside the same card, never a silently dropped file.</li>
 * </ul>
 *
 * @param contextBlock    the full card text ("" unless attached)
 * @param absentReason    non-null only in the degraded shape
 * @param readCount       documents whose bodies actually rode the card
 */
public record ChatUserDocEvidence(String contextBlock, String absentReason, int readCount) {

    /** Opening marker of the injected card (single-sourced with the gate). */
    public static final String CARD_OPEN = "<doc_upload>";
    /** Closing marker of the injected card. */
    public static final String CARD_CLOSE = "</doc_upload>";

    /** Nothing to try: the deterministic docless chain keeps its shape. */
    public static final ChatUserDocEvidence NONE =
            new ChatUserDocEvidence("", null, 0);

    /** At least one body inlined: the card rides the system prompt. */
    public static ChatUserDocEvidence attached(String contextBlock, int readCount) {
        return new ChatUserDocEvidence(contextBlock, null, readCount);
    }

    /** Documents present but no material: honest absence, text-only runs. */
    public static ChatUserDocEvidence absent(String reason) {
        return new ChatUserDocEvidence("", reason, 0);
    }

    public boolean attached() {
        return contextBlock != null && !contextBlock.isBlank();
    }

    public boolean absent() {
        return absentReason != null;
    }
}
