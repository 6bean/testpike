package com.sixbean.testpike.admin.ai.api.dto;

import java.util.List;

/**
 * Outcome of one batch document upload request.
 *
 * Partial failure is the designed shape: every accepted file is returned in
 * {@code documents} and every rejected file is itemised in {@code failures}
 * with its 1-based position, name and reason, so the caller can retry just
 * the rejected files instead of resubmitting the whole selection.
 *
 * @param total files carried in this request
 * @param successCount files the verified single-file pipeline accepted
 * @param failureCount files rejected individually (0 = whole batch landed)
 * @param documents created documents, in submission order of the good files
 * @param failures per-file rejection rows, empty when nothing was rejected
 */
public record DocumentBatchUploadView(int total, int successCount, int failureCount,
                                      List<DocumentInfoView> documents,
                                      List<DocumentBatchFailureView> failures) {
}
