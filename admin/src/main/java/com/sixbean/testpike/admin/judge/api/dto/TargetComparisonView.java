package com.sixbean.testpike.admin.judge.api.dto;

import java.util.List;

/**
 * Side-by-side view of the latest completed run per evaluated target inside one
 * eval-set version. Field for field the core read face; the bridge neither adds
 * nor recomputes anything.
 *
 * @param evalsetName  eval-set name the view was scoped to (echoed)
 * @param evalsetVersion eval-set version the view was scoped to (echoed)
 * @param comparable   true when every row was scored under the same rubric
 *                     version and the same sample snapshot
 * @param comparabilityNote when the rows are not comparable, names the
 *                     conflicting rubrics or sample snapshots and what to do
 * @param targets      one row per target, ordered by target reference
 */
public record TargetComparisonView(String evalsetName, Integer evalsetVersion,
                                   boolean comparable, String comparabilityNote,
                                   List<TargetComparisonRow> targets) {
}
