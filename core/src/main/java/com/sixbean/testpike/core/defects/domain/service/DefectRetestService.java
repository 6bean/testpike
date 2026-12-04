package com.sixbean.testpike.core.defects.domain.service;

import com.sixbean.testpike.core.defects.api.dto.DefectRetestConclusionInput;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestView;

/**
 * Defect retest loop: launch a retest batch from a defect and archive the
 * conclusion timeline. The batch itself is an ordinary execution plan built by
 * the shared regression-rehearsal chain, never a second assembly path.
 */
public interface DefectRetestService {

    /**
     * Launch a retest batch for the defect's linked case. An in-flight batch
     * (draft / published / running) is returned as-is instead of creating a
     * second one.
     */
    DefectRetestView initiate(long operatorId, long defectId);

    /**
     * Record one conclusion. Only the fixed conclusion moves the defect status,
     * and it does so through the defect state machine single source.
     */
    DefectRetestView recordConclusion(long operatorId, long defectId,
                                      DefectRetestConclusionInput input);

    /** Read face: linked batch plus the archived conclusion timeline. */
    DefectRetestView view(long defectId);
}
