package com.sixbean.testpike.admin.cases.api.dto;


/**
 * One case inside a similar-cluster row of the review queue: just enough for
 * the reviewer to tell members apart and jump to the detail page.
 */
public record CaseClusterMember(long id, String caseNo, String title, Integer status) {
}
