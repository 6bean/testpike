package com.sixbean.testpike.common.aichat;

/**
 * One user-supplied document attached to a dialog question :
 * the document upload door returns the storage object key and the display
 * name, and the stream request carries the pair through the canonicalisation
 * point {@link ChatDocAttachments} onto the run message.
 * <p>Parallel to {@link ChatImageAttachment} but a separate channel on
 * purpose: images are read by the vision/OCR door, documents are read as
 * text through the shared extractor registry and inlined as a bounded
 * {@code <doc_upload>} context card — the two never share a scene prefix or
 * a validator branch.
 *
 * @param objectKey canonical storage key ({prefix}/{projectId}/chat-doc/...)
 * issued by the upload door
 * @param fileName display label shown to the model and the user (cut, not
 * refused, when longer than {@link ChatDocAttachments#FILE_NAME_MAX_CHARS})
 */
public record ChatDocAttachment(String objectKey, String fileName) {
}
