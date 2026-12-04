package com.sixbean.testpike.core.aichat.api.dto;

/**
 * Result of the chat document upload door .
 *
 * @param objectKey canonical chat-doc storage key minted under the project
 * @param fileName display label (basename, path segments stripped)
 * @param fileType canonical DocumentFileTypes token (md/pdf/docx/...)
 * @param textChars characters the shared extractor produced
 * @param oversized true when textChars exceeds the hot inline bound
 * ai.chat.doc-attachment.inline-max-chars — the composer
 * then shows the honest detour sentence instead of a card
 */
public record ChatDocInfo(String objectKey, String fileName, String fileType,
                          int textChars, boolean oversized) {
}
