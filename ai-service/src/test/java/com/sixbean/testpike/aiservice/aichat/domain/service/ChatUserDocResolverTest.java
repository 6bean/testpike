package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.ChatUserDocEvidence;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Dialog document-attachment assembly contract ladder (chat document channel): a question carrying chat documents gains a bounded
 * {@code <doc_upload>} context card read through core's doc door, with the
 * hot inline budget, honest truncation and per-leg failure guidance.
 * <p>Same L2 isolation posture as {@code ChatUserImageResolverTest}: only
 * the core door is mocked; zero model rounds happen on this channel, so no
 * tp_ai_call_log rows are involved.
 * <p>Assertions:
 * ① no documents = NONE before any gate is read (zero config reads, zero
 * door calls — a docless turn keeps its exact old shape);
 * ② switch off with documents present = ONE honest state naming the literal
 * key and the settings path (never silent, bidirectional guard);
 * ③ switch on + reads succeed = attached card echoing every source name and
 * body, readCount matches;
 * ④ oversize body = truncated to the hot inline bound with both numbers
 * named and the full-chain extraction path spelled out;
 * ⑤ every leg fails = absent naming each failure, never a half-material
 * answer;
 * ⑥ mixed outcome = attached with the failed document named inside the
 * card (never a silently dropped document).
 */
@SpringBootTest
class ChatUserDocResolverTest {

    private static final long PROJECT = 989_160_001L;
    private static final String KEY_ENABLED = "ai.chat.doc-attachment.enabled";
    private static final String KEY_INLINE = "ai.chat.doc-attachment.inline-max-chars";

    @Autowired
    private ChatUserDocResolver resolver;

    @MockitoBean
    private CoreGateway coreGateway;

    private static ChatDocAttachment doc(String key, String name) {
        return new ChatDocAttachment(key, name);
    }

    @Test
    void doclessTurnStaysNoneBeforeAnyGateIsRead() {
        assertTrue(resolver.resolve(PROJECT, List.of()).equals(ChatUserDocEvidence.NONE));
        assertTrue(resolver.resolve(PROJECT, null).attached() == false);
        verifyNoInteractions(coreGateway);
    }

    @Test
    void switchedClosedTurnRefusesHonestlyWithoutGoingSilent() {
        when(coreGateway.getSysConfig(KEY_ENABLED)).thenReturn("false");

        ChatUserDocEvidence outcome = resolver.resolve(PROJECT,
                List.of(doc("chat/3/chat-doc/a.md", "a.md")));

        assertTrue(outcome.absent());
        assertFalse(outcome.attached());
        // R32 dual-factor guidance: literal key + literal settings path.
        assertTrue(outcome.absentReason().contains(KEY_ENABLED),
                "reason must name the literal switch key: " + outcome.absentReason());
        assertTrue(outcome.absentReason().contains("系统管理 → 系统配置"),
                "reason must name where to open it: " + outcome.absentReason());
        verify(coreGateway, never()).chatDocText(anyLong(), anyString());
    }

    @Test
    void openSwitchReadsEveryDocumentThroughTheCoreDoor() {
        when(coreGateway.getSysConfig(KEY_ENABLED)).thenReturn("true");
        when(coreGateway.getSysConfig(KEY_INLINE)).thenReturn("100");
        when(coreGateway.chatDocText(eq(PROJECT), eq("chat/3/chat-doc/a.md")))
                .thenReturn("需求点一：登录必须校验验证码");
        when(coreGateway.chatDocText(eq(PROJECT), eq("chat/3/chat-doc/b.txt")))
                .thenReturn("需求点二：验证码每分钟限发一次");

        ChatUserDocEvidence outcome = resolver.resolve(PROJECT, List.of(
                doc("chat/3/chat-doc/a.md", "prd.md"),
                doc("chat/3/chat-doc/b.txt", "补充.txt")));

        assertTrue(outcome.attached());
        assertEquals(2, outcome.readCount());
        String block = outcome.contextBlock();
        assertTrue(block.startsWith("<doc_upload>"), "card marker opens the block");
        assertTrue(block.contains("</doc_upload>"), "card marker closes the block");
        assertTrue(block.contains("《prd.md》") && block.contains("《补充.txt》"),
                "source names echo: " + block);
        assertTrue(block.contains("需求点一：登录必须校验验证码")
                && block.contains("需求点二：验证码每分钟限发一次"), "bodies ride the card");
    }

    @Test
    void oversizeBodyIsTruncatedWithBothNumbersNamed() {
        when(coreGateway.getSysConfig(KEY_ENABLED)).thenReturn("true");
        when(coreGateway.getSysConfig(KEY_INLINE)).thenReturn("10");
        when(coreGateway.chatDocText(anyLong(), anyString()))
                .thenReturn("一".repeat(40));

        ChatUserDocEvidence outcome = resolver.resolve(PROJECT,
                List.of(doc("chat/3/chat-doc/big.md", "big.md")));

        assertTrue(outcome.attached());
        String block = outcome.contextBlock();
        assertTrue(block.contains("40"), "total length must be named: " + block);
        assertTrue(block.contains("10"), "injected bound must be named: " + block);
        assertTrue(block.contains("需求提取"),
                "guidance must point at the full-chain extraction door: " + block);
        assertFalse(block.contains("一".repeat(40)), "the full body must NOT ride the card");
    }

    @Test
    void everyLegFailingAbsentsNamingEachReason() {
        when(coreGateway.getSysConfig(KEY_ENABLED)).thenReturn("true");
        when(coreGateway.getSysConfig(KEY_INLINE)).thenReturn("100");
        when(coreGateway.chatDocText(anyLong(), anyString()))
                .thenThrow(new RuntimeException("文档「x.docx」解析失败（缺少表格定义）"));

        ChatUserDocEvidence outcome = resolver.resolve(PROJECT,
                List.of(doc("chat/3/chat-doc/x.docx", "x.docx")));

        assertTrue(outcome.absent());
        assertFalse(outcome.attached());
        assertTrue(outcome.absentReason().contains("x.docx"),
                "failed input value must be named: " + outcome.absentReason());
        assertTrue(outcome.contextBlock().isEmpty());
    }

    @Test
    void mixedOutcomeKeepsGoodBodiesAndNamesTheFailedDocument() {
        when(coreGateway.getSysConfig(KEY_ENABLED)).thenReturn("true");
        when(coreGateway.getSysConfig(KEY_INLINE)).thenReturn("100");
        when(coreGateway.chatDocText(eq(PROJECT), eq("chat/3/chat-doc/ok.md")))
                .thenReturn("正常正文");
        when(coreGateway.chatDocText(eq(PROJECT), eq("chat/3/chat-doc/bad.doc"))
        ).thenThrow(new RuntimeException("解析失败"));

        ChatUserDocEvidence outcome = resolver.resolve(PROJECT, List.of(
                doc("chat/3/chat-doc/ok.md", "ok.md"),
                doc("chat/3/chat-doc/bad.doc", "bad.doc")));

        assertTrue(outcome.attached());
        assertEquals(1, outcome.readCount());
        String block = outcome.contextBlock();
        assertTrue(block.contains("正常正文"), "good body still rides the card");
        assertTrue(block.contains("《bad.doc》未读取成功"),
                "failed leg stays named inside the card: " + block);
    }
}
