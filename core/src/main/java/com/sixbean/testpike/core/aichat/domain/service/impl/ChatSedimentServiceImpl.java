package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.core.aichat.api.dto.ChatExportView;
import com.sixbean.testpike.core.aichat.api.dto.ChatSedimentView;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatSedimentService;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionExportService;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * Lands a dialog session as a knowledge document .
 * <p>The content is the export single source re-rendered in memory
 * ({@link ChatSessionExportService#renderMarkdown}: masking applied, system
 * plumbing dropped, unsealed turns excluded), then it enters the document
 * world through the shared {@link DocumentService#upload} pipeline — original
 * bytes to S3, display name, chunk parsing, dedup and audit all prescribed
 * exactly once. The default TEST_SPEC category applies: REFERENCE belongs to a
 * later batch's value domain and is deliberately not written here. A landed
 * document is finally queued on the same ai.kb.ingest routing key as every
 * other ingest trigger, so ai-service vectorizes it like any document.
 * <p>No {@code @Transactional} by design: {@code upload} itself runs without
 * one (its afterCommit publish fires immediately — same precedent), and the
 * document row is already committed before the ingest event goes out, so a
 * consumer never races an invisible row.
 */
@Service
public class ChatSedimentServiceImpl implements ChatSedimentService {

    private final ChatSessionService sessionService;
    private final ChatSessionExportService exportService;
    private final DocumentService documentService;
    private final AiGenPublisher aiGenPublisher;

    public ChatSedimentServiceImpl(ChatSessionService sessionService,
                                   ChatSessionExportService exportService,
                                   DocumentService documentService,
                                   AiGenPublisher aiGenPublisher) {
        this.sessionService = sessionService;
        this.exportService = exportService;
        this.documentService = documentService;
        this.aiGenPublisher = aiGenPublisher;
    }

    @Override
    public ChatSedimentView landAsKnowledge(long userId, long sessionId) {
        // One ownership gate, two callers: requireOwned answers 403 before the
        // export render re-checks through the same guard.
        ChatSessionInfo session = sessionService.requireOwned(sessionId, userId);
        ChatExportView export = exportService.renderMarkdown(userId, sessionId);

        // An empty dialog must not become a header-only shell document.
        if (export.turnCount() == 0) {
            throw new ServiceException("This conversation has no question-and-answer content yet, so "
                    + "a knowledge document cannot be saved: enter the first question in the input box "
                    + "below the chat dock panel, wait for the answer to finish, then click the Save "
                    + "conversation as knowledge document button again",
                    BizErrorCode.VALIDATION_ERROR);
        }

        DocumentInfo doc;
        try {
            doc = documentService.upload(userId, session.projectId(), export.filename(),
                    export.markdown().getBytes(StandardCharsets.UTF_8), null);
        } catch (ServiceException e) {
            // Same-minute re-save hits the sha256 dedup: the raw upload refusal
            // speaks in file terms, which would confuse a dialog user, so the
            // 409 is re-phrased with the dialog context before it rides out.
            if (Integer.valueOf(BizErrorCode.RESOURCE_CONFLICT).equals(e.getCode())) {
                throw new ServiceException("This conversation was just saved as knowledge (identical "
                        + "content " + displayOf(export.filename()) + "), so nothing was stored again: "
                        + "keep chatting until new content appears, then click the Save conversation "
                        + "as knowledge document button again",
                        BizErrorCode.RESOURCE_CONFLICT);
            }
            throw e;
        }

        // Parsing failed inside the sync pipeline (status=2): the document row
        // exists but is unsearchable — tell the user why instead of claiming success.
        if (doc.status() != 1) {
            throw new ServiceException("The conversation content could not be parsed into knowledge "
                    + "fragments: "
                    + (doc.errorMsg() == null ? "no failure reason was recorded" : doc.errorMsg())
                    + ", so the document stays unsearchable: adjust the conversation per that reason "
                    + "and click the Save conversation as knowledge document button again (door: the "
                    + "failed document " + doc.name() + " is listed on the requirement extraction "
                    + "page for handling)",
                    BizErrorCode.VALIDATION_ERROR);
        }

        // Trigger source of its own: TEST_SPEC rows normally wait for the F2
        // extraction path, dialog sediment queues ingest right away (null
        // category = consumer keeps the TEST_SPEC source fallback).
        aiGenPublisher.publishKbIngest(new AiKbIngestMessage(
                doc.id(), session.projectId(), userId, System.currentTimeMillis(), null));

        return new ChatSedimentView(sessionId, doc.id(), doc.name(), doc.chunkCount());
    }

    /** Display name the document list shows (upload strips the extension). */
    private static String displayOf(String filename) {
        return filename.toLowerCase().endsWith(".md")
                ? filename.substring(0, filename.length() - 3) : filename;
    }
}
