package com.sixbean.testpike.aiservice.vision.domain.service;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRerunReceipt;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Ledger of the seven vision faces. Every analysis run books a row before it
 * calls a model and seals the same row with its terminal state, so the drawer,
 * the comparison window and the prompt-version trace all read one account
 * instead of re-deriving state from the picture rows.
 *
 * <p>Two invariants hold here and nowhere else: one target carries at most one
 * live run (a second booking is refused and names the target), and a sealed row
 * never changes state again (a late finish answers the first terminal state).
 */
public interface VisionRunService {

    /** Reason key: the same target already has a live run. */
    String KEY_ALREADY_RUNNING = "vision.run.already_running";

    /** Reason key: the ledger refused to book the row. */
    String KEY_BOOKING_REFUSED = "vision.run.booking_refused";

    /** Reason key: the requested ledger row does not exist. */
    String KEY_RUN_MISSING = "vision.run.missing";

    /**
     * Book a run for one face and target. Answers the booked row, or a refused
     * view naming why no row was booked (live run on the same target, ledger
     * refusal).
     */
    VisionRunView open(VisionRunOpenRequest request);

    /**
     * Seal a running row with its terminal state. A second finish keeps the
     * first terminal state; an unknown row answers a refusal.
     */
    VisionRunView finish(long runId, VisionRunFinishRequest request);

    /** Recent rows, newest first; null filters are open. */
    List<VisionRunView> list(String feature, String targetType, String targetId, int limit);

    /** One row by id. */
    Optional<VisionRunView> findById(long runId);

    /** Previous successful answer for the same material, used by the comparison window. */
    Optional<VisionRunView> latestSameInput(String feature, String inputDigest);

    /**
     * Answer how this row can be re-run: the door token of the existing path,
     * or the registry reason key when the face has no door yet.
     */
    VisionRerunReceipt rerun(long runId);

    /** Retention sweep: drop rows created before the cutoff; answers the row count. */
    int expireBefore(Instant cutoff);

    /** Registry rows of the seven faces, in schema declaration order. */
    List<VisionFeatureRegistry.FeatureSpec> faces();
}
