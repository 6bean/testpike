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
import com.sixbean.testpike.aiservice.vision.domain.component.VisionMaterialArchive.RunMaterial;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedgerStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ledger-side face re-run: a face that archived its picture and input context
 * while running can be run again later from exactly that material, with the
 * work done by the face's own service — the ledger never grows a second
 * analysis path.
 *
 * <p>A run whose material is gone (retention, over-budget marker) or whose face
 * cannot rebuild its request is refused with the reason key that says why,
 * instead of offering a path that cannot complete.
 */
@Component
public class VisionFaceRerunDoor {

    private static final int MAX_REASON_CHARS = 200;

    private final VisionMaterialArchive archive;

    private final VisionRunLedgerStore store;

    private final VisualLocateService locateService;

    private final PopupLearnService popupLearnService;

    /** Chat-turn faces that can run again from their archived picture and context. */
    private final Map<String, VisionChatFaceRerun> chatFaces;

    @Autowired
    public VisionFaceRerunDoor(VisionMaterialArchive archive, VisionRunLedgerStore store,
                               VisualLocateService locateService,
                               PopupLearnService popupLearnService,
                               List<VisionChatFaceRerun> chatFaces) {
        this.archive = archive;
        this.store = store;
        this.locateService = locateService;
        this.popupLearnService = popupLearnService;
        Map<String, VisionChatFaceRerun> index = new LinkedHashMap<>();
        for (VisionChatFaceRerun face : chatFaces) {
            index.put(face.featureToken(), face);
        }
        this.chatFaces = Map.copyOf(index);
    }

    /** Seam without chat faces (locate/popup only). */
    public VisionFaceRerunDoor(VisionMaterialArchive archive, VisionRunLedgerStore store,
                               VisualLocateService locateService,
                               PopupLearnService popupLearnService) {
        this(archive, store, locateService, popupLearnService, List.of());
    }

    /** Re-run one ledger row from its archived material; the receipt names the new row. */
    public VisionRerunReceipt rerun(Entry row) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("feature", row.feature());
        params.put("targetType", row.targetType());
        params.put("targetId", row.targetId());
        boolean locate = Feature.VISUAL_LOCATE.token().equals(row.feature());
        boolean popup = Feature.POPUP_LEARN.token().equals(row.feature());
        VisionChatFaceRerun chatFace = chatFaces.get(row.feature());
        if (!locate && !popup && chatFace == null) {
            return VisionRerunReceipt.refused(row, VisionFeatureRegistry.REASON_MATERIAL_MISSING, params);
        }
        List<RunMaterial> materials = archive.loadForRun(row.id());
        if (materials.isEmpty()) {
            return VisionRerunReceipt.refused(row, VisionFeatureRegistry.REASON_MATERIAL_MISSING, params);
        }
        for (RunMaterial material : materials) {
            if (material.truncated() || material.bytes().length == 0) {
                params.put("bytes", String.valueOf(material.bytes().length));
                return VisionRerunReceipt.refused(row, VisionFeatureRegistry.REASON_MATERIAL_TOO_LARGE, params);
            }
        }
        try {
            if (locate) {
                locateService.locate(locateRequest(materials));
            } else if (popup) {
                popupLearnService.learn(popupRequest(materials));
            } else {
                RunMaterial picture = materials.get(0);
                chatFace.rerunFromArchivedMaterial(picture.context(), picture.bytes(), picture.mime());
            }
        } catch (RuntimeException failure) {
            params.put("reason", shortReason(failure));
            return VisionRerunReceipt.refused(row, VisionFeatureRegistry.REASON_RERUN_FAILED, params);
        }
        long newRunId = store.list(row.feature(), row.targetType(), row.targetId(), 1).stream()
                .findFirst().map(Entry::id).orElse(0L);
        return VisionRerunReceipt.replayed(row, VisionFeatureRegistry.DOOR_FACE_RERUN, newRunId);
    }

    private static VisualLocateRequest locateRequest(List<RunMaterial> materials) {
        RunMaterial picture = materials.get(0);
        Map<String, Object> context = picture.context();
        return new VisualLocateRequest(
                VisionContextValues.longOf(context.get("taskId")),
                VisionContextValues.longOf(context.get("projectId")),
                Base64.getEncoder().encodeToString(picture.bytes()),
                picture.mime() == null ? "image/png" : picture.mime(),
                candidatesOf(context.get("a11yCandidates")),
                stepOf(context.get("step")),
                VisionContextValues.textOf(context.get("action")),
                VisionContextValues.textOf(context.get("verb")));
    }

    private static PopupLearnRequest popupRequest(List<RunMaterial> materials) {
        Map<String, Object> context = materials.get(0).context();
        List<String> images = materials.stream()
                .map(material -> Base64.getEncoder().encodeToString(material.bytes()))
                .toList();
        return new PopupLearnRequest(VisionContextValues.longOf(context.get("taskId")),
                VisionContextValues.longOf(context.get("projectId")), images);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> candidatesOf(Object raw) {
        return raw instanceof List<?> list ? (List<Map<String, Object>>) list : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> stepOf(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private static String shortReason(RuntimeException failure) {
        String message = failure.getMessage() == null ? "" : failure.getMessage();
        String reason = failure.getClass().getSimpleName() + ": " + message;
        return reason.length() > MAX_REASON_CHARS ? reason.substring(0, MAX_REASON_CHARS) : reason;
    }
}
