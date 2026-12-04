package com.sixbean.testpike.admin.cases.api.dto;

import java.util.List;

/** Batch soft-delete payload: one project segment plus the ticked case ids and an optional remark carried on every audit line. */
public record BatchDeleteCasesRequest(Long projectId, List<Long> ids, String remark) {
}
