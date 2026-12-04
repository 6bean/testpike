package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Receipt of one single-picture rerun, mirroring the core ledger shape
 * one-to-one so the queue row can tell which picture started again and which
 * generation token the run owns. Status is the row state right after the
 * reset ({@code pending}); the run settles through the ordinary write-back
 * door, never through this call.
 *
 * @param imageAssetId tp_document_image row the rerun was started for
 * @param parseToken   generation token stamped on that run
 * @param status       row state right after the reset
 */
public record ImageAssetRerunReceiptView(long imageAssetId, String parseToken, String status) {
}
