package com.sixbean.testpike.admin.vision.infrastructure.remote.client;

import com.sixbean.testpike.admin.vision.api.dto.VisionFeatureView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRerunReceiptView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRunView;

import java.util.List;

/**
 * ai-service vision ledger client. Read doors serve the ledger drawer and the
 * comparison window; the re-run door answers either the existing door token
 * or the reason key that says why the face cannot be re-run from this row.
 */
public interface VisionAiClient {

    /** Registry rows of the seven vision faces, in registry order. */
    List<VisionFeatureView> features();

    /** Ledger rows newest first; every filter is optional. */
    List<VisionRunView> runs(String feature, String targetType, String targetId, int limit);

    /** One ledger row. */
    VisionRunView one(long runId);

    /** How this row can be re-run; refusals answer their reason key. */
    VisionRerunReceiptView rerun(long runId);
}
