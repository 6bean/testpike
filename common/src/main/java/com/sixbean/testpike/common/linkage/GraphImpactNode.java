package com.sixbean.testpike.common.linkage;

/**
 * One object reached by the unified graph read.
 *
 * @param objectType bus token of the reached object (case / requirement /
 *                   web_element / defect)
 * @param objectId   primary key of the reached row
 * @param projectId  owning project, always the origin object's project —
 *                   rows from other projects never enter the answer
 * @param label      readable name for display (title / case number / element name)
 * @param viaPath    hop the row was reached through, e.g. {@code origin},
 *                   {@code impact-ledger}, {@code requirement->cases},
 *                   {@code cases->elements}; first origin wins when several
 *                   paths reach the same row, so the audit trail stays stable
 */
public record GraphImpactNode(String objectType,
                              long objectId,
                              long projectId,
                              String label,
                              String viaPath) {
}
