package com.sixbean.testpike.common.aichat;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Canonicalisation of the chat document-attachment channel ,
 * mirroring the {@link ChatImageAttachments} posture: one validation point,
 * admin mirrors the wire shape, core canonicalises when opening the run,
 * ai-service consumes the canonical list without re-checking. Foreign-scene
 * keys are refused by name so a document entry can never point at another
 * channel's bytes (H1 horizontal-access red line, same as images).
 */
public final class ChatDocAttachments {

    /** Storage scene of this channel (StorageKeys.SCENES member). */
    public static final String SCENE = "chat-doc";

    /** Canonical key shape: [prefix/]projectId/chat-doc/yyyyMM/uuid8-name. */
    private static final Pattern KEY_SHAPE = Pattern.compile(
            "^(?:[^/]+/)?(\\d+)/" + SCENE + "/(\\d{6})/[^/?#]+$");

    /** Display bound of the file label — longer names are cut, not refused. */
    public static final int FILE_NAME_MAX_CHARS = 120;

    /** Application-point master switch (V692 seed, shipped ON per R32). */
    public static final String KEY_ENABLED = "ai.chat.doc-attachment.enabled";
    /** Hot-updatable inline text bound (V692 seed, default 8000 chars). */
    public static final String KEY_INLINE_MAX_CHARS = "ai.chat.doc-attachment.inline-max-chars";
    /** Fallback when the inline-cap key is unreadable. */
    public static final int DEFAULT_INLINE_MAX_CHARS = 8000;

    private ChatDocAttachments() {
    }

    /**
     * Validate + normalise one request's document attachments.
     *
     * @param attachments raw wire list, may be null (old-shape request)
     * @param maxDocs     hot cap resolved by the caller (shared composer
     *                    attachment bound, no second number)
     * @return canonical list, insertion order kept, never null
     * @throws ServiceException naming the offending value or both cap numbers
     */
    public static List<ChatDocAttachment> canonicalize(List<ChatDocAttachment> attachments,
                                                       int maxDocs) {
        if (attachments == null || attachments.isEmpty()) {
            return List.of();
        }
        if (attachments.size() > maxDocs) {
            throw new ServiceException("对话文档附件超出单条问题上限（本次 " + attachments.size() // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    + " 份，上限 " + maxDocs + " 份），请减少附件后重新发送", // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("chat.attach.doc.too_many", attachments.size(), maxDocs);
        }
        List<ChatDocAttachment> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ChatDocAttachment attachment : attachments) {
            String key = attachment == null || attachment.objectKey() == null
                    ? "" : attachment.objectKey().trim();
            if (key.isEmpty()) {
                throw new ServiceException("文档附件缺少存储键（上传未成功时不应发送该附件）", // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("chat.attach.doc.key_missing");
            }
            Matcher matcher = KEY_SHAPE.matcher(key);
            if (!matcher.matches()) {
                throw new ServiceException("文档附件存储键不符合对话文档通道格式：" + key, // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("chat.attach.doc.key_invalid", key);
            }
            if (seen.add(key)) {
                out.add(new ChatDocAttachment(key, label(attachment.fileName())));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Read the project-slice segment of a canonical key.
     *
     * @throws ServiceException naming the key when it is not a chat-doc key
     */
    public static long projectIdOf(String objectKey) {
        return ChatAttachmentKeyShape.projectIdOf(KEY_SHAPE, objectKey,
                "文档附件存储键不符合对话文档通道格式：");
    }

    private static String label(String fileName) {
        String trimmed = fileName == null ? "" : fileName.trim();
        return trimmed.length() <= FILE_NAME_MAX_CHARS
                ? trimmed : trimmed.substring(0, FILE_NAME_MAX_CHARS);
    }
}
