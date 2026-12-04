package com.sixbean.testpike.admin.ai.api.dto;

/**
 * One rejected file inside a batch document upload.
 *
 * @param index 1-based position of the file within the submitted selection
 * @param fileName original name of the rejected file (retry entry for the UI)
 * @param reason human-readable rejection message from the upload pipeline
 * @param messageKey stable localized error key (null for unkeyed failures)
 * @param params positional values interpolated by the locale sentence
 */
public record DocumentBatchFailureView(int index, String fileName, String reason,
                                       String messageKey, Object[] params) {
}
