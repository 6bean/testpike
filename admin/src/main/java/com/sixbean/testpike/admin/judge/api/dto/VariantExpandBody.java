package com.sixbean.testpike.admin.judge.api.dto;

import java.util.List;

/**
 * Inbound body of the variant-expansion door. The caller declares which seed
 * material to expand — {@code "evalset"} takes the hand-authored rows of one
 * evaluation set, {@code "requirement"} takes one requirement point — together
 * with the strategy codes to apply and how many rows to produce.
 * <p>Operator identity is deliberately absent: it comes from the session, never
 * from the payload, so a client cannot book a run under someone else's name.
 */
public record VariantExpandBody(Long projectId, String sourceType, String setName,
                                Long requirementId, List<String> strategies, Integer count) {
}
