package com.sixbean.testpike.core.batch.api.dto;

import java.util.List;

/**
 * Frozen write drafted for the batch family of MCP confirm landing domains
 * (exec.start / exec.pause / exec.resume / exec.rerun_failed). The operator id is the
 * draft initiator captured at issuance — landing replays it verbatim, so the batch
 * write keeps the drafter's identity while the audit row keeps the confirmer's.
 * Fields irrelevant to one domain stay null and are simply not read by its handler.
 */
public record BatchDraftPayload(Long batchId, EnvOverrideInput envOverrides,
                                List<BatchChangeRef> changedRefs, Integer expectedVersion,
                                Long operatorId) {
}
