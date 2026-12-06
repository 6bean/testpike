package com.sixbean.testpike.admin.knowledge.api.dto;

/**
 * Snapshot of one asynchronous knowledge rebuild run as the admin bridge
 * answers it. {@code status} is a closed literal (RUNNING / DONE / FAILED);
 * the rebuild summary is present only once the run reached DONE and
 * {@code message} carries the failure reason for FAILED.
 */
public record KnowledgeRebuildRunView(String runToken, String status, String message,
                                      KnowledgeRebuildResultView result) {
}
