package com.sixbean.testpike.admin.aichat.api.controller;

import com.sixbean.testpike.common.storage.Upload;
import com.sixbean.testpike.common.storage.UploadChannel;

import com.sixbean.testpike.admin.aichat.api.dto.ChatDocView;
import com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreChatDocClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Upload door for documents the user attaches to a dialog question
 * .
 * <p>Thin by rule, mirroring {@link AiChatImageController}: the login
 * identity comes from the session context, the H1 project guard runs
 * before core is reached at all, and the feature switch, format/size
 * gates, extraction and the inline verdict stay single-sourced in core —
 * no second copy here.
 */
@RestController
@RequestMapping("/api/v1/ai/chat/docs")
public class AiChatDocController {

    private final CoreChatDocClient chatDocClient;
    private final ProjectAccessGuard accessGuard;

    public AiChatDocController(CoreChatDocClient chatDocClient,
                               ProjectAccessGuard accessGuard) {
        this.chatDocClient = chatDocClient;
        this.accessGuard = accessGuard;
    }

    /** Upload one chat document into the caller's project segment. */
    @Upload(UploadChannel.CHAT_DOC)
    @PostMapping
    @RequirePermission("perm:aichat:use")
    public Response<ChatDocView> upload(@RequestParam long projectId,
                                        @RequestPart("file") MultipartFile file)
            throws IOException {
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, projectId);
        return Response.builderSuccess(chatDocClient.uploadChatDoc(projectId,
                file.getOriginalFilename(), file.getContentType(), file.getBytes()));
    }
}
