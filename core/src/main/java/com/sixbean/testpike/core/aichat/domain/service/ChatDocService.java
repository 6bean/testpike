package com.sixbean.testpike.core.aichat.domain.service;

import com.sixbean.testpike.core.aichat.api.dto.ChatDocInfo;

/**
 * Chat document-attachment door : stores uploaded document
 * bytes under the chat-doc scene and answers whether their extracted text
 * fits the inline context budget of a dialog question.
 */
public interface ChatDocService {

    /** Store one document for a dialog question and report its inline verdict. */
    ChatDocInfo upload(long projectId, String fileName, byte[] content);

    /**
     * Extracted text of one stored chat document, project-slice guarded.
     * Consumed by the ai-service assembly stage when building the
     * {@code <doc_upload>} context card.
     */
    String readText(long projectId, String objectKey);
}
