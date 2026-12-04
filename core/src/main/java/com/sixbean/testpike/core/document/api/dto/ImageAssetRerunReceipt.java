package com.sixbean.testpike.core.document.api.dto;

/**
 * Receipt of one single-picture rerun. The reviewer gets back which picture
 * the run belongs to and the generation token of that run, so the queue row
 * can show the in-progress state and open the process trail of exactly this
 * attempt instead of guessing from timestamps. Status is the row state right
 * after the reset ({@code pending}); the run settles through the ordinary
 * write-back door.
 *
 * @param imageAssetId tp_document_image row the rerun was started for
 * @param parseToken   generation token stamped on that run
 * @param status       row state right after the reset
 */
public record ImageAssetRerunReceipt(long imageAssetId, String parseToken, String status) {
}
