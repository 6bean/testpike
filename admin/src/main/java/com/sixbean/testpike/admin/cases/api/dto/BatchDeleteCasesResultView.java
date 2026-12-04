package com.sixbean.testpike.admin.cases.api.dto;

import java.util.List;

/** Outcome of one batch soft-delete call: carried count, moved count and the per-case failures left for a retry. */
public record BatchDeleteCasesResultView(int total, int succeeded, List<BatchDeleteFailureItemView> failures) {
}
