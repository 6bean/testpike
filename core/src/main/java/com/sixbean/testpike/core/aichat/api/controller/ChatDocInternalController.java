package com.sixbean.testpike.core.aichat.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.storage.Upload;
import com.sixbean.testpike.common.storage.UploadChannel;
import com.sixbean.testpike.core.aichat.api.dto.ChatDocInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatDocService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Internal door for chat document uploads . admin forwards the
 * multipart bytes here after its login-context and H1 project guard; every
 * semantic gate (feature switch, format, size, extraction, inline verdict)
 * stays single-sourced in core. The text read door backs the ai-service
 * assembly stage that builds the {@code <doc_upload>} context card.
 */
@RestController
@RequestMapping("/internal/ai-chat/docs")
public class ChatDocInternalController {

    private final ChatDocService chatDocService;

    public ChatDocInternalController(ChatDocService chatDocService) {
        this.chatDocService = chatDocService;
    }

    /** Store one document under the project segment and return the inline verdict. */
    @Upload(UploadChannel.CHAT_DOC)
    @PostMapping
    public Response<ChatDocInfo> upload(@RequestParam long projectId,
                                        @RequestPart("file") MultipartFile file)
            throws IOException {
        return Response.builderSuccess(chatDocService.upload(
                projectId, file.getOriginalFilename(), file.getBytes()));
    }

    /** Extracted text of one stored chat document (project-slice guarded in the service). */
    @GetMapping("/text")
    public Response<String> text(@RequestParam long projectId,
                                 @RequestParam String objectKey) {
        return Response.builderSuccess(chatDocService.readText(projectId, objectKey));
    }
}
