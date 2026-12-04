package com.sixbean.testpike.admin.requirement.api.dto;

import java.util.List;

/** One cursor window of a batch reattachment run plus the settle mark the page watches for. */
public record RequirementReanchorEventsView(String runId, Long projectId, long cursor,
                                            boolean finished, List<RequirementReanchorEventView> events) {
}
