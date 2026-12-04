package com.sixbean.testpike.admin.requirement.api.dto;

/** One process-event row of a batch reattachment run (shared tail window shape). */
public record RequirementReanchorEventView(long cursor, String level, String summary,
                                           String detail, String landedAt) {
}
