package com.sixbean.testpike.common.aichat;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Canonicalisation contract of the chat document-attachment channel
 * . Mirrors the chat-image posture: a malformed or foreign
 * scene key is refused BY NAME before anything lands, duplicates collapse
 * keeping the first arrival, the count cap refuses naming both numbers,
 * an over-long display name is cut and a null input is a legal empty
 * channel so older request shapes keep working with zero drift.
 */
class ChatDocAttachmentsTest {

    private static final String KEY = "tp/101/chat-doc/202611/ab12cd34-需求说明.md";

    @Test
    void nullAndEmptyInputIsLegalEmptyChannel() {
        assertTrue(ChatDocAttachments.canonicalize(null, 8).isEmpty());
        assertTrue(ChatDocAttachments.canonicalize(List.of(), 8).isEmpty());
    }

    @Test
    void canonicalKeyIsAcceptedAndKeepsInsertionOrder() {
        String other = "tp/101/chat-doc/202611/ff00aa11-plan.docx";
        List<ChatDocAttachment> out = ChatDocAttachments.canonicalize(
                List.of(new ChatDocAttachment(KEY, "需求说明.md"),
                        new ChatDocAttachment(other, "plan.docx")), 8);
        assertEquals(2, out.size());
        assertEquals(KEY, out.get(0).objectKey());
        assertEquals(other, out.get(1).objectKey());
    }

    @Test
    void blankKeyRefusesNamingTheMissingValue() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ChatDocAttachments.canonicalize(
                        List.of(new ChatDocAttachment("  ", "a.md")), 8));
        assertTrue(ex.getMessage().contains("存储键"));
    }

    @Test
    void foreignSceneKeyIsRefusedByName() {
        String imageKey = "tp/101/chat-image/202611/ab12cd34-shot.png";
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ChatDocAttachments.canonicalize(
                        List.of(new ChatDocAttachment(imageKey, "shot.png")), 8));
        // The refusal quotes the offending value (R63 element one).
        assertTrue(ex.getMessage().contains(imageKey), ex.getMessage());
    }

    @Test
    void overCapRefusalQuotesBothNumbers() {
        List<ChatDocAttachment> three = Arrays.asList(
                new ChatDocAttachment("tp/1/chat-doc/202611/x1-a.md", "a.md"),
                new ChatDocAttachment("tp/1/chat-doc/202611/x2-b.md", "b.md"),
                new ChatDocAttachment("tp/1/chat-doc/202611/x3-c.md", "c.md"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> ChatDocAttachments.canonicalize(three, 2));
        assertTrue(ex.getMessage().contains("3"), ex.getMessage());
        assertTrue(ex.getMessage().contains("2"), ex.getMessage());
    }

    @Test
    void duplicateKeysCollapseKeepingFirstArrival() {
        List<ChatDocAttachment> out = ChatDocAttachments.canonicalize(
                List.of(new ChatDocAttachment(KEY, "first.md"),
                        new ChatDocAttachment(KEY, "second.md")), 8);
        assertEquals(1, out.size());
        assertEquals("first.md", out.get(0).fileName());
    }

    @Test
    void overLongFileNameIsCutNotRefused() {
        String longName = "x".repeat(300) + ".md";
        List<ChatDocAttachment> out = ChatDocAttachments.canonicalize(
                List.of(new ChatDocAttachment(KEY, longName)), 8);
        assertEquals(ChatDocAttachments.FILE_NAME_MAX_CHARS,
                out.get(0).fileName().length());
    }

    /** Every refusal carries the stable key plus the positional values the locale sentence interpolates. */
    @Test
    void refusalsCarryLocalizableKeys() {
        ServiceException overCap = assertThrows(ServiceException.class, () ->
                ChatDocAttachments.canonicalize(List.of(
                        new ChatDocAttachment("tp/101/chat-doc/202611/a1-a.md", "a.md"),
                        new ChatDocAttachment("tp/101/chat-doc/202611/b2-b.md", "b.md")), 1));
        assertEquals("chat.attach.doc.too_many", overCap.getMessageKey());
        assertEquals(2, ((Number) overCap.getParams()[0]).intValue());
        assertEquals(1, ((Number) overCap.getParams()[1]).intValue());

        ServiceException noKey = assertThrows(ServiceException.class, () ->
                ChatDocAttachments.canonicalize(
                        List.of(new ChatDocAttachment("  ", "a.md")), 8));
        assertEquals("chat.attach.doc.key_missing", noKey.getMessageKey());

        ServiceException badKey = assertThrows(ServiceException.class, () ->
                ChatDocAttachments.canonicalize(
                        List.of(new ChatDocAttachment("no/such/shape", "a.md")), 8));
        assertEquals("chat.attach.doc.key_invalid", badKey.getMessageKey());
        assertEquals("no/such/shape", badKey.getParams()[0]);
    }

    @Test
    void projectIdOfReadsSliceSegmentAndRefusesForeignKeys() {
        assertEquals(101L, ChatDocAttachments.projectIdOf(KEY));
        assertThrows(ServiceException.class,
                () -> ChatDocAttachments.projectIdOf("tp/9/exec-artifact/202611/x-run.zip"));
    }
}
