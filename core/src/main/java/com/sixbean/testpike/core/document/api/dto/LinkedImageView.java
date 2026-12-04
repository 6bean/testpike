package com.sixbean.testpike.core.document.api.dto;

/**
 * One linked prototype picture as the extraction context plane consumes it:
 * the chunk the picture illustrates, the asset identity, its body-flow anchor
 * heading and the structured transcription summary card. Only rows the
 * matching ledger already took effect on (status linked) are ever returned,
 * so an unconfirmed semantic candidate can never reach the model context.
 * The trailing url is the asset view channel for the same picture
 * (fail-soft: a stored object that cannot be signed yields null, the card
 * itself still lands).
 */
public record LinkedImageView(long chunkId, long imageId, String anchorHeading,
                              String summary, double confidence, String channel,
                              String url) {
}
