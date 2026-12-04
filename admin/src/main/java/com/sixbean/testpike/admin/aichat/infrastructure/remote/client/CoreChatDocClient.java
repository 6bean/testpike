package com.sixbean.testpike.admin.aichat.infrastructure.remote.client;

import com.sixbean.testpike.admin.aichat.api.dto.ChatDocView;

/**
 * Dialog document upload bridge .
 * Byte passthrough only: the feature switch, format/size gates, text
 * extraction and the inline verdict live single-sourced in core.
 */
public interface CoreChatDocClient {

    ChatDocView uploadChatDoc(long projectId, String filename, String contentType, byte[] content);
}
