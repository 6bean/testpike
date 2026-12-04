package com.sixbean.testpike.admin.cases.api.dto;

/** One case that could not be moved to the recycle bin, with the message key and params the list needs to localise the reason. */
public record BatchDeleteFailureItemView(long caseId, String reason, String messageKey, Object[] params) {
}
