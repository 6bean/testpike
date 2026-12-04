package com.sixbean.testpike.aiservice.vision.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import com.sixbean.testpike.aiservice.locate.api.dto.VisualLocateRequest;
import com.sixbean.testpike.aiservice.locate.domain.service.VisualLocateService;
import com.sixbean.testpike.aiservice.popuplearn.api.dto.PopupLearnRequest;
import com.sixbean.testpike.aiservice.popuplearn.domain.service.PopupLearnService;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRerunReceipt;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionChatFaceRerun;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionContextValues;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionMaterialArchive;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Live-database proof of the ledger-side face re-run: the door reads back the
 * picture the face archived for that very run together with the stored input
 * context, hands both to the face's own service, and books the work there; a
 * run whose material is gone is refused with a reason key instead of re-running
 * on nothing.
 */
@SpringBootTest
class VisionFaceRerunDoorTest {

    private static final String TARGET_PREFIX = "vision-rerun-door-it-";

    @Autowired
    private VisionMaterialArchive archive;

    @Autowired
    private VisionRunLedgerStore store;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearRows() {
        jdbcTemplate.update("DELETE FROM tp_vision_material WHERE target_id LIKE ?", TARGET_PREFIX + "%");
        jdbcTemplate.update("DELETE FROM tp_vision_run WHERE target_id LIKE ?", TARGET_PREFIX + "%");
    }

    private static String newTarget() {
        return TARGET_PREFIX + UUID.randomUUID();
    }

    private static Map<String, Object> locateContext() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("taskId", 4242L);
        context.put("projectId", 7L);
        context.put("a11yCandidates", List.of(Map.of("name", "signin", "role", "button")));
        context.put("step", Map.of("index", 3, "action", "click"));
        context.put("action", "click");
        context.put("verb", "signin");
        return context;
    }

    @Test
    void locateRerunSendsTheArchivedPictureAndStoredContext() {
        String targetId = newTarget();
        long runId = store.start(Feature.VISUAL_LOCATE.token(),
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE, targetId,
                "digest-locate", "v1", "vision-model");
        byte[] picture = new byte[]{1, 2, 3, 4, 5};
        archive.archiveForRun(runId, Feature.VISUAL_LOCATE.token(),
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE, targetId, "image/png",
                picture, locateContext());
        RecordingLocateService locate = new RecordingLocateService();
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, locate, expected -> {
            throw new AssertionError("popup learn must not run for a locate row");
        });

        Entry row = store.findById(runId).orElseThrow();
        VisionRerunReceipt receipt = door.rerun(row);

        assertEquals(VisionRerunReceipt.OUTCOME_REPLAYED, receipt.outcome());
        assertEquals(VisionFeatureRegistry.DOOR_FACE_RERUN, receipt.door());
        assertNull(receipt.reasonKey());
        assertNotNull(locate.captured, "the face service must be the one doing the work");
        assertArrayEquals(picture, Base64.getMimeDecoder().decode(locate.captured.screenshotB64()),
                "the re-run must send the very bytes the face archived");
        assertEquals(4242L, locate.captured.taskId());
        assertEquals(7L, locate.captured.projectId());
        assertEquals(1, locate.captured.a11yCandidates().size(),
                "the element candidates must come back, otherwise the re-run asks a weaker question");
        assertEquals("click", locate.captured.action());
        assertEquals("signin", locate.captured.verb());
    }

    @Test
    void popupRerunSendsEveryArchivedFrameInOrder() {
        String targetId = newTarget();
        long runId = store.start(Feature.POPUP_LEARN.token(),
                VisionFeatureRegistry.TARGET_POPUP_RULE, targetId, "digest-popup", "v1", "vision-model");
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("taskId", 99L);
        context.put("projectId", 8L);
        byte[] first = new byte[]{10, 11};
        byte[] second = new byte[]{12, 13, 14};
        archive.archiveForRun(runId, Feature.POPUP_LEARN.token(), VisionFeatureRegistry.TARGET_POPUP_RULE,
                targetId, "image/png", first, context);
        archive.archiveForRun(runId, Feature.POPUP_LEARN.token(), VisionFeatureRegistry.TARGET_POPUP_RULE,
                targetId, "image/png", second, context);
        RecordingPopupLearnService popup = new RecordingPopupLearnService();
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, request -> {
            throw new AssertionError("visual locate must not run for a popup row");
        }, popup);

        VisionRerunReceipt receipt = door.rerun(store.findById(runId).orElseThrow());

        assertEquals(VisionRerunReceipt.OUTCOME_REPLAYED, receipt.outcome());
        assertNotNull(popup.captured);
        assertEquals(2, popup.captured.images().size(), "every monitored frame must come back");
        assertArrayEquals(first, Base64.getMimeDecoder().decode(popup.captured.images().get(0)));
        assertArrayEquals(second, Base64.getMimeDecoder().decode(popup.captured.images().get(1)));
        assertEquals(99L, popup.captured.taskId());
        assertEquals(8L, popup.captured.projectId());
    }

    @Test
    void aRunWithoutArchivedMaterialIsRefusedWithTheReasonKey() {
        String targetId = newTarget();
        long runId = store.start(Feature.VISUAL_LOCATE.token(),
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE, targetId, "digest-gone", "v1", "vision-model");
        RecordingLocateService locate = new RecordingLocateService();
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, locate, request -> {
            throw new AssertionError("no face may run when the material is gone");
        });

        VisionRerunReceipt receipt = door.rerun(store.findById(runId).orElseThrow());

        assertEquals(VisionRerunReceipt.OUTCOME_REFUSED, receipt.outcome());
        assertEquals(VisionFeatureRegistry.REASON_MATERIAL_MISSING, receipt.reasonKey());
        assertNull(locate.captured, "a refusal must not burn a model call");
    }

    @Test
    void userImageRerunHandsTheArchivedPictureAndTurnContextToItsFace() {
        String targetId = newTarget();
        long runId = store.start(Feature.USER_IMAGE.token(), VisionFeatureRegistry.TARGET_CHAT_TURN,
                targetId, "digest-user-image", "v1", "vision-model");
        byte[] picture = new byte[]{21, 22, 23};
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("projectId", 11L);
        context.put("chatSessionId", 12L);
        context.put("label", "screen.png");
        context.put("objectKey", "chat/screen.png");
        archive.archiveForRun(runId, Feature.USER_IMAGE.token(), VisionFeatureRegistry.TARGET_CHAT_TURN,
                targetId, "image/png", picture, context);
        RecordingChatFace face = new RecordingChatFace(Feature.USER_IMAGE.token());
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, request -> {
            throw new AssertionError("no locate call for a chat picture");
        }, request -> {
            throw new AssertionError("no popup call for a chat picture");
        }, List.of(face));

        VisionRerunReceipt receipt = door.rerun(store.findById(runId).orElseThrow());

        assertEquals(VisionRerunReceipt.OUTCOME_REPLAYED, receipt.outcome());
        assertEquals(VisionFeatureRegistry.DOOR_FACE_RERUN, receipt.door());
        assertArrayEquals(picture, face.image, "the face must get the very bytes it archived");
        assertEquals("image/png", face.mime);
        assertEquals(11L, VisionContextValues.longOf(face.context.get("projectId")));
        assertEquals("screen.png", face.context.get("label"));
        assertEquals("chat/screen.png", face.context.get("objectKey"));
    }

    @Test
    void failureScreenshotRerunHandsTheArchivedExecutionAndDiagnosisToItsFace() {
        String targetId = newTarget();
        long runId = store.start(Feature.FAILURE_SCREENSHOT.token(), VisionFeatureRegistry.TARGET_CHAT_TURN,
                targetId, "digest-failure", "v1", "vision-model");
        byte[] picture = new byte[]{31, 32};
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("projectId", 21L);
        context.put("executionId", 22L);
        context.put("errorDetail", "element not found: #login");
        archive.archiveForRun(runId, Feature.FAILURE_SCREENSHOT.token(),
                VisionFeatureRegistry.TARGET_CHAT_TURN, targetId, "image/png", picture, context);
        RecordingChatFace face = new RecordingChatFace(Feature.FAILURE_SCREENSHOT.token());
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, request -> {
            throw new AssertionError("no locate call for a failure screenshot");
        }, request -> {
            throw new AssertionError("no popup call for a failure screenshot");
        }, List.of(face));

        VisionRerunReceipt receipt = door.rerun(store.findById(runId).orElseThrow());

        assertEquals(VisionRerunReceipt.OUTCOME_REPLAYED, receipt.outcome());
        assertArrayEquals(picture, face.image);
        assertEquals(21L, VisionContextValues.longOf(face.context.get("projectId")));
        assertEquals(22L, VisionContextValues.longOf(face.context.get("executionId")));
        assertEquals("element not found: #login", face.context.get("errorDetail"),
                "the diagnosis text the model read must come back, otherwise the re-run asks a different question");
    }

    @Test
    void aFaceThatCannotBeReplayedIsRefusedInsteadOfGuessing() {
        String targetId = newTarget();
        long runId = store.start(Feature.USER_IMAGE.token(), VisionFeatureRegistry.TARGET_CHAT_TURN,
                targetId, "digest-chat", "v1", "vision-model");
        VisionFaceRerunDoor door = new VisionFaceRerunDoor(archive, store, request -> {
            throw new AssertionError("no locate call for a chat picture");
        }, request -> {
            throw new AssertionError("no popup call for a chat picture");
        });

        VisionRerunReceipt receipt = door.rerun(store.findById(runId).orElseThrow());

        assertEquals(VisionRerunReceipt.OUTCOME_REFUSED, receipt.outcome());
        assertEquals(VisionFeatureRegistry.REASON_MATERIAL_MISSING, receipt.reasonKey());
    }

    /** Stub that records the archived material the door handed to a chat face. */
    private static final class RecordingChatFace implements VisionChatFaceRerun {

        private final String token;

        private Map<String, Object> context;

        private byte[] image;

        private String mime;

        private RecordingChatFace(String token) {
            this.token = token;
        }

        @Override
        public String featureToken() {
            return token;
        }

        @Override
        public void rerunFromArchivedMaterial(Map<String, Object> context, byte[] image, String mime) {
            this.context = context;
            this.image = image;
            this.mime = mime;
        }
    }

    /** Stub that records the request it was handed instead of calling a model. */
    private static final class RecordingLocateService implements VisualLocateService {

        private VisualLocateRequest captured;

        @Override
        public Map<String, Object> locate(VisualLocateRequest request) {
            this.captured = request;
            return Map.of("located", true);
        }
    }

    /** Stub that records the request it was handed instead of calling a model. */
    private static final class RecordingPopupLearnService implements PopupLearnService {

        private PopupLearnRequest captured;

        @Override
        public Map<String, Object> learn(PopupLearnRequest request) {
            this.captured = request;
            return Map.of("learned", true);
        }
    }
}
