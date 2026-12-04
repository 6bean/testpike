package com.sixbean.testpike.admin.requirement.api.dto;

import java.util.List;

/** Batch reattachment result over one project's open anchor losses. */
public record RequirementAnchorSweepView(long total, long reanchored, long unchanged, long notFound,
                                         List<RequirementReanchorView> unresolved) {
}
