package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.sixbean.testpike.common.aichat.ChatDocAttachments;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.common.storage.StorageKeys;
import com.sixbean.testpike.core.aichat.api.dto.ChatDocInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatDocService;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.document.domain.component.extractor.DocumentTextExtractors;
import com.sixbean.testpike.core.executor.domain.component.StorageRouter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;

/**
 * Chat document upload door . The operation order is the whole
 * safety story, same posture as {@code ChatImageServiceImpl}: the project
 * segment must exist first, then the feature gate (switched OFF refuses
 * with the setting path and the key named, never silence — R32), then the
 * format gate resolves the canonical type through the single source (image
 * tokens bounce back to the picture door so the two channels never mix
 * scenes), then the size gate (ai.doc.max-size-mb, hot, quoted by number in
 * the refusal), and only after all three pass do bytes land under a
 * canonical chat-doc key minted by StorageKeys. A refused upload therefore
 * leaves zero orphan objects behind.
 * <p>Text extraction runs through {@link DocumentTextExtractors} — the same
 * registry the document chain uses, so the chat door can never drift from
 * what the extraction chain can actually read (R40). The oversized verdict
 * (text length vs the hot ai.chat.doc-attachment.inline-max-chars bound) is
 * produced here so the composer can show the honest detour card immediately
 * at pick time instead of failing at send time.
 */
@Service
public class ChatDocServiceImpl implements ChatDocService {

    /** Document size ceiling shared with the document chain (V-key, hot). */
    static final String MAX_SIZE_MB_KEY = "ai.doc.max-size-mb";
    /** Fallback ceiling when the key is unreadable (chain default). */
    static final int DEFAULT_MAX_SIZE_MB = 50;

    private final JdbcTemplate jdbcTemplate;
    private final StorageRouter storageRouter;
    private final DocumentTextExtractors extractors;
    private final SystemConfigReader configReader;

    public ChatDocServiceImpl(JdbcTemplate jdbcTemplate, StorageRouter storageRouter,
                              DocumentTextExtractors extractors, SystemConfigReader configReader) {
        this.jdbcTemplate = jdbcTemplate;
        this.storageRouter = storageRouter;
        this.extractors = extractors;
        this.configReader = configReader;
    }

    @Override
    public ChatDocInfo upload(long projectId, String fileName, byte[] content) {
        requireProject(projectId);
        if (!configReader.getBoolean(ChatDocAttachments.KEY_ENABLED, true)) {
            throw new ServiceException("Chat document attachments are currently turned off: search "
                    + ChatDocAttachments.KEY_ENABLED + " in System Settings > Configuration "
                    + "Management, enable it and retry; to run the full extraction chain instead, "
                    + "upload this document on the Extraction page", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.chatDocumentAttachmentsAre", ChatDocAttachments.KEY_ENABLED);
        }
        String fileType = DocumentFileTypes.resolve(fileName);
        if (DocumentFileTypes.isImage(fileType)) {
            throw new ServiceException("\"" + basename(fileName) + "\" is an image: use the "
                    + "Insert images entry in the chat window instead — pictures ride the "
                    + "image channel, the document door only accepts text files",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.isAnImageUse", basename(fileName));
        }
        int sizeMb = Math.max(1, configReader.getInt(MAX_SIZE_MB_KEY, DEFAULT_MAX_SIZE_MB));
        if (content == null || content.length == 0) {
            throw new ServiceException("The document body is empty, so it cannot be attached to "
                    + "the chat (file: " + basename(fileName) + "): confirm the file was saved, "
                    + "then click Insert images in the attachment panel and pick it again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.documentBodyIsEmpty", basename(fileName));
        }
        if (content.length > sizeMb * 1024L * 1024L) {
            throw new ServiceException("The document is " + (content.length / (1024 * 1024))
                    + " MB, above the " + sizeMb + " MB limit: split it and upload in parts, "
                    + "or raise the ceiling (key " + MAX_SIZE_MB_KEY + ") in System Settings, "
                    + "then retry", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.documentIsMbAbove", (content.length / (1024 * 1024)), sizeMb, MAX_SIZE_MB_KEY);
        }
        String objectKey = StorageKeys.build(storageRouter.keyPrefix(), projectId,
                ChatDocAttachments.SCENE, fileName);
        storageRouter.systemProvider().put(objectKey, content, DocumentFileTypes.contentTypeOf(fileType));
        String text = extractText(fileType, content, basename(fileName));
        int inlineMax = Math.max(1, configReader.getInt(
                ChatDocAttachments.KEY_INLINE_MAX_CHARS, ChatDocAttachments.DEFAULT_INLINE_MAX_CHARS));
        return new ChatDocInfo(objectKey, basename(fileName), fileType,
                text.length(), text.length() > inlineMax);
    }

    @Override
    public String readText(long projectId, String objectKey) {
        long owner = ChatDocAttachments.projectIdOf(objectKey);
        if (owner != projectId) {
            throw new ServiceException("This chat document belongs to another project (uploaded "
                    + "under project id " + owner + "): switch to that project with the project "
                    + "selector in the top bar, or click Insert images and upload it again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.chatDocumentBelongsTo", owner);
        }
        if (!storageRouter.systemProvider().exists(objectKey)) {
            throw new ServiceException("The chat document no longer exists or was cleaned up "
                    + "(storage key: " + objectKey + "): reopen the AI Chat page, click "
                    + "Insert images in the chat window and attach it again before sending",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.chatDocumentNoLonger", objectKey);
        }
        String fileType = DocumentFileTypes.resolve(objectKey);
        byte[] bytes = storageRouter.systemProvider().get(objectKey);
        return extractText(fileType, bytes, basename(objectKey));
    }

    /** Extract through the shared registry; IOException becomes an honest refusal naming the file. */
    private String extractText(String fileType, byte[] content, String displayName) {
        try {
            return extractors.extract(fileType, content);
        } catch (IOException | ServiceException ex) {
            throw new ServiceException("Parsing document \"" + displayName + "\" failed ("
                    + ex.getMessage() + "): go to the Extraction page to register it for the "
                    + "full extraction chain, or convert it to .md/.txt and upload again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.parsingDocumentFailedGo", displayName, ex.getMessage());
        }
    }

    private void requireProject(long projectId) {
        Long hostProject = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tp_project WHERE id = ?", Long.class, projectId);
        if (hostProject == null || hostProject == 0) {
            throw new ServiceException("Project " + projectId + " does not exist, so the chat "
                    + "document cannot be uploaded: switch the top bar to an existing project, "
                    + "then upload again from the AI Chat page", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.doc.projectDoesNotExist", projectId);
        }
    }

    /** Display label = basename only (path segments stripped). */
    private static String basename(String raw) {
        String base = raw == null ? "" : raw;
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) {
            base = base.substring(slash + 1);
        }
        return base.trim();
    }
}
