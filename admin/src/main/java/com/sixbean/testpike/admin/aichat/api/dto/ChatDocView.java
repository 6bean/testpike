package com.sixbean.testpike.admin.aichat.api.dto;

/**
 * Admin mirror of core's chat document upload verdict .
 * <p>The composer keeps the object key for the question's document channel
 * and shows the detour card off the oversized flag — core alone decides
 * whether the extracted text fits the inline budget
 * {@code ai.chat.doc-attachment.inline-max-chars}.
 *
 * @param objectKey canonical chat-doc storage key minted under the project
 * @param fileName display label returned by core
 * @param fileType canonical document type token (md/pdf/docx/...)
 * @param textChars characters the shared extractor produced
 * @param oversized true when the text exceeds the inline budget
 */
public record ChatDocView(String objectKey, String fileName, String fileType,
                          int textChars, boolean oversized) {
}
