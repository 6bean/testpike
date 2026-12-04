package com.sixbean.testpike.aiservice.vision.domain.service.impl;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRerunReceipt;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry.FeatureSpec;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedgerStore;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ledger body: the two invariants of the interface live in {@link #open} and
 * {@link #finish}; the rest delegates to the storage door so the drawer pages
 * without loading the account.
 */
@Service
public class VisionRunServiceImpl implements VisionRunService {

    private final VisionRunLedgerStore store;

    private final org.springframework.beans.factory.ObjectProvider<VisionFaceRerunDoor> faceRerunDoorProvider;

    public VisionRunServiceImpl(VisionRunLedgerStore store) {
        this(store, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public VisionRunServiceImpl(VisionRunLedgerStore store,
                                org.springframework.beans.factory.ObjectProvider<VisionFaceRerunDoor> faceRerunDoorProvider) {
        this.store = store;
        this.faceRerunDoorProvider = faceRerunDoorProvider;
    }

    @Override
    public VisionRunView open(VisionRunOpenRequest request) {
        if (request == null) {
            throw new IllegalArgumentException(
                    "vision run request is required; consequence=no row is booked");
        }
        FeatureSpec spec = VisionFeatureRegistry.spec(request.feature());
        String targetType = textOr(request.targetType(), spec.targetType());
        String targetId = request.targetId() == null ? "" : request.targetId().trim();
        if (targetId.isEmpty()) {
            throw new IllegalArgumentException("targetId is required for vision face " + spec.token()
                    + "; consequence=the run cannot name its business object, so no row is booked");
        }
        if (store.hasRunning(spec.token(), targetType, targetId)) {
            return VisionRunView.refused(spec.token(), targetType, targetId, KEY_ALREADY_RUNNING,
                    "vision face " + spec.token() + " already has a running analysis for "
                            + targetType + "/" + targetId
                            + "; wait for that run to reach a terminal state before starting another");
        }
        long id = store.start(spec.token(), targetType, targetId, request.inputDigest(),
                request.promptVersion(), request.model());
        if (id <= 0L) {
            return VisionRunView.refused(spec.token(), targetType, targetId, KEY_BOOKING_REFUSED,
                    "the vision ledger refused to book face " + spec.token() + " for "
                            + targetType + "/" + targetId
                            + "; consequence=the run has no ledger row and cannot be replayed later");
        }
        return store.findById(id).map(VisionRunView::from)
                .orElseGet(() -> VisionRunView.refused(spec.token(), targetType, targetId,
                        KEY_BOOKING_REFUSED,
                        "vision run " + id + " was booked but cannot be read back;"
                                + " consequence=the run has no ledger row to seal"));
    }

    @Override
    public VisionRunView finish(long runId, VisionRunFinishRequest request) {
        if (request == null || !VisionRunLedger.terminal(request.status())) {
            throw new IllegalArgumentException("finish status must be one of succeeded, failed or refused, got "
                    + (request == null ? "null" : request.status())
                    + "; consequence=the running row is left untouched");
        }
        Optional<Entry> found = store.findById(runId);
        if (found.isEmpty()) {
            return VisionRunView.refused(null, null, null, KEY_RUN_MISSING,
                    "vision run " + runId + " does not exist; consequence=no ledger row was updated");
        }
        Entry current = found.get();
        if (!VisionRunLedger.STATUS_RUNNING.equals(current.status())) {
            return VisionRunView.from(current);
        }
        store.finish(runId, request.status(), request.outputJson(), request.errorKey(),
                request.errorText(), request.promptTokens(), request.completionTokens(),
                request.durationMs());
        return store.findById(runId).map(VisionRunView::from).orElseGet(() -> VisionRunView.from(current));
    }

    @Override
    public List<VisionRunView> list(String feature, String targetType, String targetId, int limit) {
        return store.list(blankToNull(feature), blankToNull(targetType), blankToNull(targetId), limit)
                .stream().map(VisionRunView::from).toList();
    }

    @Override
    public Optional<VisionRunView> findById(long runId) {
        return store.findById(runId).map(VisionRunView::from);
    }

    @Override
    public Optional<VisionRunView> latestSameInput(String feature, String inputDigest) {
        return store.latestSameInput(blankToNull(feature), inputDigest).map(VisionRunView::from);
    }

    @Override
    public VisionRerunReceipt rerun(long runId) {
        Optional<Entry> found = store.findById(runId);
        if (found.isEmpty()) {
            return VisionRerunReceipt.refusedMissing(runId);
        }
        Entry current = found.get();
        FeatureSpec spec = VisionFeatureRegistry.spec(current.feature());
        Map<String, String> params = Map.of("feature", spec.token(),
                "targetType", current.targetType(), "targetId", current.targetId());
        if (!spec.rerunnable()) {
            return VisionRerunReceipt.refused(current, spec.rerunDoor(), params);
        }
        if (spec.rerunMode() == VisionFeatureRegistry.RerunMode.FACE_RERUN) {
            // The door pulls the face services, which pull the recorder, which pulls this
            // service: the provider resolves it after the context is up instead of looping.
            VisionFaceRerunDoor door = faceRerunDoorProvider == null
                    ? null : faceRerunDoorProvider.getIfAvailable();
            if (door == null) {
                return VisionRerunReceipt.refused(current,
                        VisionFeatureRegistry.REASON_MATERIAL_MISSING, params);
            }
            return door.rerun(current);
        }
        return VisionRerunReceipt.existingDoor(current, spec.rerunDoor(), params);
    }

    @Override
    public int expireBefore(Instant cutoff) {
        if (cutoff == null) {
            throw new IllegalArgumentException(
                    "retention cutoff is required; consequence=no row is removed");
        }
        return store.expireBefore(cutoff);
    }

    @Override
    public List<FeatureSpec> faces() {
        return VisionFeatureRegistry.all();
    }

    private static String textOr(String value, String fallback) {
        String trimmed = value == null ? null : value.trim();
        return trimmed == null || trimmed.isEmpty() ? fallback : trimmed;
    }

    private static String blankToNull(String value) {
        String trimmed = value == null ? null : value.trim();
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }
}
