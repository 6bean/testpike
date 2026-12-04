package com.sixbean.testpike.aiservice.vision.domain.component;

import java.util.Map;

/**
 * A chat-turn face that can run again from the picture and input context it
 * kept while running. The ledger-side re-run door hands the archived material
 * to the face itself instead of growing a second analysis path.
 */
public interface VisionChatFaceRerun {

    /** Vision face token this handler serves. */
    String featureToken();

    /**
     * Run the face again from archived material. Throws when the face cannot
     * run right now (for example the vision model is no longer configured), so
     * the door refuses with the reason instead of pretending a re-run happened.
     */
    void rerunFromArchivedMaterial(Map<String, Object> context, byte[] image, String mime);
}
