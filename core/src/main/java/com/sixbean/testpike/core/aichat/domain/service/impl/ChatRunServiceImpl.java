package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.aichat.ChatDocAttachments;
import com.sixbean.testpike.common.aichat.ChatImageAttachment;
import com.sixbean.testpike.common.aichat.ChatImageAttachments;
import com.sixbean.testpike.common.aichat.ChatObjectRef;
import com.sixbean.testpike.common.aichat.ChatObjectRefs;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiChatRunMessage;
import com.sixbean.testpike.core.aichat.api.dto.ChatRunInfo;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.component.ChatFrameType;
import com.sixbean.testpike.core.aichat.domain.service.ChatFrameService;
import com.sixbean.testpike.core.aichat.domain.service.ChatRunPublisher;
import com.sixbean.testpike.core.aichat.domain.service.ChatRunService;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Dialog run opening . Composition, not a second
 * state machine: session ownership through {@link ChatSessionService}, the two
 * turn rows through {@link ChatFrameService} (the user echo is sealed with the
 * existing close rule, the assistant placeholder with the existing open rule),
 * the dispatch through {@link ChatRunPublisher}.
 * <p>Row order matters for reconnect honesty: the user echo is opened and
 * closed inside the same transaction, so a client that reconnects mid-run
 * replays exactly the streaming assistant block — finished turns are served
 * from the message body, never re-faked as live.
 * <p>Knife 4b: the @-mention chips are canonicalised here — the ONE validation
 * point of the chain (admin mirrors the wire shape, ai-service consumes the
 * canonical list) — before they ride the run message. A refusal (bad kind,
 * blank title, cap overrun) happens BEFORE any ledger row lands, so a refused
 * run leaves no half-written turn behind.
 * <p>Knife 1 : the failure-badge deep link stores its execution pointer
 * in the session whitelist context (already project-slice checked at the
 * session door); opening a run folds that id into the broker message so the
 * ai-service side can fetch the diagnosis. Extraction lives here — the one
 * door that reads the context — never re-parsed by any other consumer.
 */
@Service
public class ChatRunServiceImpl implements ChatRunService {

    private final ChatSessionService sessionService;
    private final ChatFrameService frameService;
    private final ChatRunPublisher runPublisher;
    private final ConfigService configService;
    private final ObjectMapper objectMapper;

    public ChatRunServiceImpl(ChatSessionService sessionService,
                              ChatFrameService frameService,
                              ChatRunPublisher runPublisher,
                              ConfigService configService,
                              ObjectMapper objectMapper) {
        this.sessionService = sessionService;
        this.frameService = frameService;
        this.runPublisher = runPublisher;
        this.configService = configService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public ChatRunInfo openRun(long sessionId, long userId, String prompt,
                               List<ChatObjectRef> refObjects,
                               List<ChatImageAttachment> attachments,
                               boolean systemManager, String questionContextJson,
                               List<ChatDocAttachment> docAttachments) {
        if (prompt == null || prompt.isBlank()) {
            throw new ServiceException("The chat question is empty, so the run was refused: enter the "
                    + "question in the input box of the chat dock panel and click Send",
                    BizErrorCode.VALIDATION_ERROR);
        }
        List<ChatObjectRef> canonicalRefs = ChatObjectRefs.canonicalize(
                refObjects, intConfig(ChatObjectRefs.KEY_MAX_REFS, ChatObjectRefs.DEFAULT_MAX_REFS));
        List<ChatImageAttachment> canonicalImages = ChatImageAttachments.canonicalize(
                attachments, intConfig(ChatImageAttachments.KEY_MAX_IMAGES,
                        ChatImageAttachments.DEFAULT_MAX_IMAGES));
        // Document attachments obey the SAME composer cap number (no second
        // key exists) and the SAME single validation point.
        List<ChatDocAttachment> canonicalDocs = ChatDocAttachments.canonicalize(
                docAttachments, intConfig(ChatImageAttachments.KEY_MAX_IMAGES,
                        ChatImageAttachments.DEFAULT_MAX_IMAGES));
        ChatSessionInfo session = sessionService.requireOwned(sessionId, userId);
        // H1 at the run door : a chat-image key carries its
        // issuing project segment — a key minted under another project is a
        // horizontal reach, refused by name before any ledger row lands.
        for (ChatImageAttachment attachment : canonicalImages) {
            long issuerProject = ChatImageAttachments.projectIdOf(attachment.objectKey());
            if (issuerProject != session.projectId()) {
                throw new ServiceException("The image attachment belongs to another project (storage "
                        + "key " + attachment.objectKey() + "), so sending was refused: upload the "
                        + "picture again from the chat dock and click Send",
                        BizErrorCode.VALIDATION_ERROR);
            }
        }
        // H1 same posture for the chat-doc channel : the key's project
        // segment must equal the session's segment before any row lands.
        for (ChatDocAttachment attachment : canonicalDocs) {
            long issuerProject = ChatDocAttachments.projectIdOf(attachment.objectKey());
            if (issuerProject != session.projectId()) {
                throw new ServiceException("The document attachment belongs to another project "
                        + "(storage key " + attachment.objectKey() + "), so sending was refused: "
                        + "upload the document again from the chat dock and click Send",
                        BizErrorCode.VALIDATION_ERROR);
            }
        }
        // the per-question page anchor is checked at the SAME
        // whitelist door the session shell owns (one reconciliation point,
        // never a second validator) — an unknown key, a nested value or a
        // foreign project segment is refused here, BEFORE any ledger row lands.
        String questionContext = questionContextJson == null || questionContextJson.isBlank()
                ? null
                : sessionService.normalizeContextWhitelist(questionContextJson, session.projectId());
        long userMessageId = questionContext == null
                ? frameService.openMessage(sessionId, "user", prompt.strip())
                : frameService.openMessage(sessionId, "user", prompt.strip(), questionContext);
        // (write face): a question that carries user images books
        // ONE state frame on its own user turn BEFORE the seal — the durable
        // ledger of which objectKeys shipped with the question, so a later
        // turn can replay the pictures across messages instead of asking the
        // user to paste again. Display posture is untouched: the dock reducer
        // gives user rows no process area and history reload rebuilds bodies
        // for assistant rows only, so this frame never renders (red line:
        // zero visual drift, frame-granularity replay semantics unchanged).
        if (!canonicalImages.isEmpty()) {
            frameService.appendFrame(sessionId, userMessageId, ChatFrameType.STATE,
                    "This question carries " + canonicalImages.size() + " image attachments",
                    imageLedgerMetaJson(canonicalImages));
        }
        // Same ledger posture for the chat-doc channel: the (objectKey,
        // fileName) pairs book ONE state frame on the user turn so a later
        // turn or an audit read can tell exactly which documents shipped
        // with the question (no new frame type, no schema change).
        if (!canonicalDocs.isEmpty()) {
            frameService.appendFrame(sessionId, userMessageId, ChatFrameType.STATE,
                    "This question carries " + canonicalDocs.size() + " document attachments",
                    docLedgerMetaJson(canonicalDocs));
        }
        frameService.closeMessage(userMessageId, "done");
        long assistantMessageId = frameService.openMessage(sessionId, "assistant", null);
        // the session context follows the anchor the user just
        // asked from — folded AFTER the turn rows landed (a refused question
        // never reaches here), and silent when nothing actually moves (R28).
        if (questionContext != null) {
            sessionService.applyQuestionContext(sessionId, questionContext);
        }
        // The run pointer folds this question's executionId ahead of the
        // session-level deep link: the anchor the user just sent from wins.
        Long executionPointer = questionContext == null ? null : executionPointerOf(questionContext);
        if (executionPointer == null) {
            executionPointer = executionPointerOf(session.contextJson());
        }
        runPublisher.publishRun(new AiChatRunMessage(sessionId, assistantMessageId,
                session.projectId(), userId, prompt.strip(), canonicalRefs,
                executionPointer, canonicalImages, canonicalDocs, systemManager,
                org.springframework.context.i18n.LocaleContextHolder
                        .getLocale().toLanguageTag()));
        return new ChatRunInfo(userMessageId, assistantMessageId);
    }

    /**
 * Structured value of the user-image ledger frame : the
 * canonical (objectKey, fileName) pairs in canonicalisation order, under
 * the {@code chatImages} meta key — the dataMoment precedent of a typed
 * meta_json value that the replay scanner reads without re-parsing any
 * prose. Built with Jackson so a user-chosen file name can never break
 * out of the JSON.
 */
    private String imageLedgerMetaJson(List<ChatImageAttachment> images) {
        var root = objectMapper.createObjectNode();
        var booked = root.putArray("chatImages");
        for (ChatImageAttachment image : images) {
            booked.addObject()
                    .put("objectKey", image.objectKey())
                    .put("fileName", image.fileName());
        }
        return root.toString();
    }

    /**
     * Structured value of the chat-doc ledger frame — the canonical
     * (objectKey, fileName) pairs under the {@code chatDocs} meta key, the
     * same typed-meta posture as the image ledger (built with Jackson so a
     * user-chosen file name can never break out of the JSON).
     */
    private String docLedgerMetaJson(List<ChatDocAttachment> docs) {
        var root = objectMapper.createObjectNode();
        var booked = root.putArray("chatDocs");
        for (ChatDocAttachment doc : docs) {
            booked.addObject()
                    .put("objectKey", doc.objectKey())
                    .put("fileName", doc.fileName());
        }
        return root.toString();
    }

    /**
     * Read the whitelist context's executionId, if the session was opened from
     * a failure badge. Malformed context is treated as no pointer rather than
     * a refusal: the row was already validated at the session door, and a
     * broken legacy value must not block the user from asking a question.
     */
    private Long executionPointerOf(String contextJson) {
        if (contextJson == null || contextJson.isBlank()) {
            return null;
        }
        try {
            JsonNode pointer = objectMapper.readTree(contextJson).get("executionId");
            if (pointer == null || pointer.isNull()) {
                return null;
            }
            long id = pointer.isNumber() ? pointer.asLong()
                    : Long.parseLong(pointer.asText().trim());
            return id > 0 ? id : null;
        } catch (Exception malformed) {
            return null;
        }
    }

    /**
     * Hot-readable integer cap (K8): one fallback posture for all three run-door
     * bounds (chips, images, documents share the reader — no second copy of the
     * parse-and-fallback logic). An unreadable value falls back to the seeded
     * default instead of blocking the question.
     */
    private int intConfig(String key, int fallback) {
        try {
            return Math.max(1, Integer.parseInt(configService
                    .getValue(key, String.valueOf(fallback)).trim()));
        } catch (NumberFormatException brokenValue) {
            return fallback;
        }
    }
}
