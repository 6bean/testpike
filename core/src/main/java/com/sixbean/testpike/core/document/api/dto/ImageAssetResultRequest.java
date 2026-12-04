package com.sixbean.testpike.core.document.api.dto;

/**
 * Internal write-back body for one embedded-picture asset transcription run.
 * Two guards stand in front of the row: {@code parseToken} names the run that
 * owns it (a single-picture rerun stamps a fresh token, so an older run that
 * answers late is refused), and the row's transcribe_status keeps its
 * terminal shape (done is terminal, pending/failed accept a receipt).
 *
 * @param parseToken generation token of the run that produced this receipt;
 *                   null only for legacy rows never dispatched under a token
 */
public record ImageAssetResultRequest(boolean success, String summary, String summaryJson,
                                      String errorMsg, String sourceType,
                                      String ocrText, String ocrEngine,
                                      Integer ocrStatus, String ocrError,
                                      String parseToken) {
}
