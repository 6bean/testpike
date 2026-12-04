package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry of the seven vision faces: for each face it answers which business
 * object it targets, which prompt family it reads, and whether a re-run door
 * exists today. The feature tokens come from {@link Feature} (single source of
 * truth for the output contract), so a face can never be registered here
 * without also having a schema shape.
 *
 * <p>Re-run wiring is stated honestly. A face whose input material is archived
 * can dispatch through the ledger-side face re-run (the picture plus the stored
 * input context rebuild the same request); the remaining unarchived faces report
 * {@link RerunMode#NO_DOOR} with a reason key instead of offering a path that
 * cannot complete. The document picture faces dispatch through the single
 * picture re-transcription door, which is the one re-run path already in service.
 */
public final class VisionFeatureRegistry {

    /** How a face can be re-run today. */
    public enum RerunMode {
        /** The caller walks an existing door outside the ledger; the token names it. */
        DISPATCH,
        /** The ledger re-runs the face itself from its archived picture and context. */
        FACE_RERUN,
        /** No dispatchable door yet; the reason key says why, in user words. */
        NO_DOOR
    }

    /**
     * One face's registry row.
     *
     * @param feature       schema face (single source)
     * @param targetType    business object kind the run targets
     * @param promptFamily  prompt template family token for this face
     * @param rerunMode     whether a re-run door exists and who walks it
     * @param rerunDoor     door token for a re-runnable face, reason key for NO_DOOR
     */
    public record FeatureSpec(Feature feature, String targetType, String promptFamily,
                              RerunMode rerunMode, String rerunDoor) {

        public String token() {
            return feature.token();
        }

        public boolean rerunnable() {
            return rerunMode != RerunMode.NO_DOOR;
        }
    }

    /** Target type of document pictures (summary and transcript faces). */
    public static final String TARGET_DOCUMENT_IMAGE = "document-image";

    /** Target type of a chat turn carrying a picture. */
    public static final String TARGET_CHAT_TURN = "chat-turn";

    /** Target type of one execution failure record. */
    public static final String TARGET_EXECUTION_FAILURE = "execution-failure";

    /** Target type of one learned popup rule. */
    public static final String TARGET_POPUP_RULE = "popup-rule";

    /** Reason key: chat pictures are not archived as re-runnable material. */
    public static final String REASON_CHAT_MATERIAL = "vision.rerun.chat_material_missing";

    /** Reason key: the execution screenshot is not archived. */
    public static final String REASON_EXECUTION_MATERIAL = "vision.rerun.execution_material_missing";

    /** Reason key: popup learning needs the source page, which is not archived. */
    public static final String REASON_POPUP_MATERIAL = "vision.rerun.popup_material_missing";

    /** Reason key: the transcript is produced by the whole-document path, not one picture. */
    public static final String REASON_TRANSCRIPT_LEVEL = "vision.rerun.transcript_document_level";

    /** Reason key: the archived picture is gone (retention or never kept). */
    public static final String REASON_MATERIAL_MISSING = "vision.rerun.material_missing";

    /** Reason key: the archived picture was over the size budget, so only a marker row remains. */
    public static final String REASON_MATERIAL_TOO_LARGE = "vision.rerun.material_too_large";

    /** Reason key: the face re-run was attempted and failed; the rerun receipt carries the cause. */
    public static final String REASON_RERUN_FAILED = "vision.rerun.failed";

    /** Door token of the ledger-side face re-run (archived picture plus stored context). */
    public static final String DOOR_FACE_RERUN = "vision-face-rerun";

    /** Door token of the single picture re-transcription path. */
    public static final String DOOR_DOCUMENT_IMAGE = "document-image-retranscribe";

    private static final List<FeatureSpec> ORDERED = List.of(
            new FeatureSpec(Feature.PROTOTYPE_SUMMARY, TARGET_DOCUMENT_IMAGE,
                    "vision.prototype-summary", RerunMode.DISPATCH, DOOR_DOCUMENT_IMAGE),
            new FeatureSpec(Feature.VERBATIM_TRANSCRIPT, TARGET_DOCUMENT_IMAGE,
                    "vision.verbatim-transcript", RerunMode.NO_DOOR, REASON_TRANSCRIPT_LEVEL),
            new FeatureSpec(Feature.FAILURE_SCREENSHOT, TARGET_CHAT_TURN,
                    "vision.failure-screenshot", RerunMode.FACE_RERUN, DOOR_FACE_RERUN),
            new FeatureSpec(Feature.USER_IMAGE, TARGET_CHAT_TURN,
                    "vision.user-image", RerunMode.FACE_RERUN, DOOR_FACE_RERUN),
            new FeatureSpec(Feature.VISUAL_LOCATE, TARGET_EXECUTION_FAILURE,
                    "vision.visual-locate", RerunMode.FACE_RERUN, DOOR_FACE_RERUN),
            new FeatureSpec(Feature.POPUP_LEARN, TARGET_POPUP_RULE,
                    "vision.popup-learn", RerunMode.FACE_RERUN, DOOR_FACE_RERUN),
            new FeatureSpec(Feature.FAILURE_ATTRIBUTION, TARGET_EXECUTION_FAILURE,
                    "vision.failure-attribution", RerunMode.NO_DOOR, REASON_EXECUTION_MATERIAL));

    private static final Map<String, FeatureSpec> SPECS = index(ORDERED);

    private VisionFeatureRegistry() {
    }

    private static Map<String, FeatureSpec> index(List<FeatureSpec> specs) {
        Map<String, FeatureSpec> index = new LinkedHashMap<>();
        for (FeatureSpec spec : specs) {
            index.put(spec.token(), spec);
        }
        return Collections.unmodifiableMap(index);
    }

    /** All registry rows, in schema declaration order of the seven faces. */
    public static List<FeatureSpec> all() {
        return ORDERED;
    }

    /** Row of one face; refuses an unknown token by naming it. */
    public static FeatureSpec spec(Feature feature) {
        FeatureSpec spec = SPECS.get(feature.token());
        if (spec == null) {
            throw new IllegalArgumentException(
                    "vision face not registered: " + feature.token()
                            + "; consequence=the run cannot be booked, add the face to VisionFeatureRegistry first");
        }
        return spec;
    }

    /** Row of one face by token; refuses an unknown token by naming it. */
    public static FeatureSpec spec(String token) {
        FeatureSpec spec = token == null ? null : SPECS.get(token.trim());
        if (spec == null) {
            throw new IllegalArgumentException(
                    "vision face not registered: " + token
                            + "; consequence=the run cannot be booked, pick one of " + SPECS.keySet());
        }
        return spec;
    }
}
