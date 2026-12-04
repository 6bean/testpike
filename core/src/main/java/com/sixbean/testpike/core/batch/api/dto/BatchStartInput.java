package com.sixbean.testpike.core.batch.api.dto;

import java.util.List;

/**
 * Batch start request body: the start endpoint accepts an optional body, and not sending it from the web has no impact.
 * <p>Use a wrapper body instead of a bare EnvOverrideInput: it reserves extension fields, and under required=false a null body and null envOverrides have the same semantics.
 * null envOverrides are normalized to no override.
 *
 * @param envOverrides environment overrides (all null means no override).
 * @param changedRefs objects named by a CI/API change set; when present the
 *                    hot-updatable exec.selection.* knobs may shrink the run
 *                    to the risk subset with every skip disclosed. null or
 *                    empty = no change context, all members run (the legacy
 *                    web start sends neither field).
 */
public record BatchStartInput(EnvOverrideInput envOverrides, List<BatchChangeRef> changedRefs) {
}
