package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.ChatUserDocEvidence;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.aichat.ChatDocAttachments;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Dialog document-attachment assembly (chat document channel): when a
 * question carries chat documents and the channel switch is on, every
 * stored document is read through core's single doc door
 * (GET /internal/ai-chat/docs/text, ownership + presence + extraction all
 * enforced there) and the bodies ride the system prompt as one bounded
 * {@code <doc_upload>} context card — the model quotes the uploaded spec
 * instead of guessing from the question alone.
 * <p>Gate posture (one application point, one switch, R32 shipped-on):
 * <ul>
 * <li>no documents = NONE before any config read: the turn keeps its exact
 * pre-channel prompt shape, zero door calls;</li>
 * <li>switch {@code ai.chat.doc-attachment.enabled} off with documents
 * present = ONE honest state sentence naming the literal key and the
 * settings path — a user who attached files must always learn why they
 * were not read (never silence, bidirectional guard);</li>
 * <li>every leg fails = absent naming each reason; the door sentences
 * already carry the three guidance elements (failed value, fix path,
 * consequence), this resolver never rewrites them;</li>
 * <li>a mixed outcome still answers: unread documents stay named inside
 * the card, good bodies are kept.</li>
 * </ul>
 * <p>Budget posture: each body is cut at the hot
 * {@code ai.chat.doc-attachment.inline-max-chars} bound and the cut is
 * spelled out with both numbers, pointing at the full-chain extraction
 * door (the requirement-extraction page) so the user can reach the
 * complete-material
 * path in one step. Zero model rounds are burned on this channel and no
 * call-log rows appear — the text already exists after extraction.
 */
@Service
public class ChatUserDocResolver {

    /** Channel switch (V692 seed, factory on per R32). */
    static final String KEY_ENABLED = ChatDocAttachments.KEY_ENABLED;
    /** Per-body injected character bound (V692 seed, hot-tunable). */
    static final String KEY_INLINE_MAX_CHARS = ChatDocAttachments.KEY_INLINE_MAX_CHARS;

    private static final Logger log = LoggerFactory.getLogger(ChatUserDocResolver.class);

    private final CoreGateway coreGateway;

    public ChatUserDocResolver(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /**
     * Build the bounded document card for one question. A docless turn
     * short-circuits to {@link ChatUserDocEvidence#NONE} before the gate is
     * read — zero config reads, zero door calls, the exact old shape.
     */
    public ChatUserDocEvidence resolve(long projectId, List<ChatDocAttachment> docs) {
        if (docs == null || docs.isEmpty()) {
            return ChatUserDocEvidence.NONE;
        }
        if (!SysConfigBooleans.on(coreGateway.getSysConfig(KEY_ENABLED))) {
            // Closed with files in hand = visible refusal, not silence:
            // the sentence names the key and where to open it.
            return ChatUserDocEvidence.absent(DenialGuidanceFrame.switchClosed(
                    "对话随问文档读取", KEY_ENABLED) + "；本次回答仅基于提问文字。");
        }
        int inlineMax = Math.max(1, SysConfigInts.positiveInt(
                coreGateway.getSysConfig(KEY_INLINE_MAX_CHARS),
                ChatDocAttachments.DEFAULT_INLINE_MAX_CHARS));
        StringBuilder block = new StringBuilder(ChatUserDocEvidence.CARD_OPEN).append('\n');
        List<String> failureLines = new ArrayList<>();
        int read = 0;
        for (ChatDocAttachment attachment : docs) {
            String label = attachment.fileName() == null || attachment.fileName().isBlank()
                    ? attachment.objectKey() : attachment.fileName();
            try {
                String text = coreGateway.chatDocText(projectId, attachment.objectKey());
                String body = text == null ? "" : text.strip();
                if (body.isEmpty()) {
                    // Honest empty-material leg: named inside the block with
                    // the fix path spelled out, never a fabricated quote.
                    failureLines.add(label + "：解析结果为空文本");
                    block.append("【文档《").append(label)
                            .append("》未读取成功】解析结果为空文本——可在「需求提取」页注册该文档"
                                    + "走全链提取，或检查文件是否为纯图片扫描件").append('\n');
                    continue;
                }
                if (body.length() > inlineMax) {
                    body = body.substring(0, inlineMax)
                            + "（正文共 " + body.length() + " 字符，超出注入上限 " + inlineMax
                            + " 字符，其余未注入——可在「需求提取」页将该文档注册走全链提取）";
                }
                read++;
                block.append("【文档《").append(label).append("》正文】\n")
                        .append(body).append('\n');
            } catch (RuntimeException legFailure) {
                // Enhancement leg: name the failed document, keep the good
                // bodies. Door sentences already carry fix guidance.
                log.warn("Chat document reading leg failed projectId={} key={} err={}",
                        projectId, attachment.objectKey(), legFailure.getMessage());
                failureLines.add(label + "：" + legFailure.getMessage());
                block.append("【文档《").append(label).append("》未读取成功】")
                        .append(legFailure.getMessage()).append('\n');
            }
        }
        if (read == 0) {
            return ChatUserDocEvidence.absent("对话文档未读取成功（"
                    + String.join("；", failureLines)
                    + "），本次回答仅基于提问文字。");
        }
        block.append(ChatUserDocEvidence.CARD_CLOSE);
        log.info("Chat document reading done projectId={} success={} failed={}",
                projectId, read, failureLines.size());
        return ChatUserDocEvidence.attached(block.toString().strip(), read);
    }
}
