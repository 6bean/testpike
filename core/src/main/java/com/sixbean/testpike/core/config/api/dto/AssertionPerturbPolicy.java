package com.sixbean.testpike.core.config.api.dto;

import java.util.Set;

/**
 * Platform-side posture of the assertion-validity probe channel
 * (mutation check, replay segment). Read fresh on every planning round so all
 * four knobs hot-update without a restart.
 *
 * @param enabled master switch; off = the planner dispatches nothing
 * @param sampleRate share of probeable assertion rows that ride a probe
 * task, integer percent 0..100 (0 = channel off)
 * @param families allow-list of perturbation family names; empty = all
 * families open; an off family downgrades to field_null,
 * and field_null being off too drops the row
 * @param batchMax ceiling of probe tasks one planning round may create
 */
public record AssertionPerturbPolicy(boolean enabled, int sampleRate,
                                     Set<String> families, int batchMax) {

    /** True when the family rides the channel under the current allow-list. */
    public boolean familyAllowed(String family) {
        return families == null || families.isEmpty() || families.contains(family);
    }
}
