package com.sixbean.testpike.core.aichat.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiChatRunMessage;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.service.impl.ChatRunServiceImpl;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.executor.domain.component.InMemoryConfigServiceStub;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Document-attachment door contract : the run door canonicalises the
 * chat-doc list at the single validation point (shared composer cap, no
 * second number), re-checks every storage key against the session's project
 * segment (H1) and books one ledger frame on the user turn, mirroring the
 * user-image posture exactly. Old wire payloads without the field still
 * open runs with an empty canonical list — zero drift.
 */
class ChatRunDocAttachmentsTest {

    private static final long SESSION_ID = 9L;
    private static final long USER_ID = 7L;
    private static final long PROJECT_ID = 7L;

    private static ChatSessionInfo session() {
        return new ChatSessionInfo(SESSION_ID, PROJECT_ID, USER_ID, "t", 0, null, 1, 0L, 0L);
    }

    private record Door(ChatRunServiceImpl service,
                        ChatRunDoorFakes.LedgerFrames frames,
                        ChatRunDoorFakes.CapturingPublisher publisher) {

        /** The one run message the door published, or null when the run never got out. */
        AiChatRunMessage onlyMessage() {
            return publisher.published.size() == 1 ? publisher.published.get(0) : null;
        }
    }

    private static Door door(ConfigService config) {
        ChatRunDoorFakes.LedgerFrames frames = new ChatRunDoorFakes.LedgerFrames();
        ChatRunDoorFakes.CapturingPublisher publisher = new ChatRunDoorFakes.CapturingPublisher();
        return new Door(new ChatRunServiceImpl(new ChatRunDoorFakes.SessionDoor(session()),
                frames, publisher, config, new ObjectMapper()), frames, publisher);
    }

    private static List<ChatDocAttachment> docs(String... keysWithNames) {
        List<ChatDocAttachment> out = new java.util.ArrayList<>();
        for (String pair : keysWithNames) {
            int split = pair.indexOf('|');
            out.add(new ChatDocAttachment(pair.substring(0, split),
                    split + 1 < pair.length() ? pair.substring(split + 1) : null));
        }
        return out;
    }

    @Test
    void canonicalDocsRideTheRunMessageAndBookOneLedgerFrame() {
        Door door = door(new InMemoryConfigServiceStub(Map.of()));

        // duplicate key folds to one entry; blank label normalises to ""
        door.service().openRun(SESSION_ID, USER_ID, "看这份文档", List.of(), List.of(),
                false, null,
                docs("tp/7/chat-doc/202611/dddd4444-spec.docx| spec.docx ",
                        "tp/7/chat-doc/202611/dddd4444-spec.docx|dup",
                        "tp/7/chat-doc/202611/eeee5555-notes.txt|notes.txt"));

        AiChatRunMessage sent = door.onlyMessage();
        assertNotNull(sent, "the run must publish with the canonical doc list");
        assertEquals(List.of(
                        new ChatDocAttachment("tp/7/chat-doc/202611/dddd4444-spec.docx", "spec.docx"),
                        new ChatDocAttachment("tp/7/chat-doc/202611/eeee5555-notes.txt", "notes.txt")),
                sent.docAttachments(),
                "dedup + label trim happen at the ONE door, order kept");
        assertEquals(1, door.frames().calls.stream()
                .filter(call -> call.startsWith("frame:state:") && call.contains("This question carries 2 document attachments"))
                .count(), "one doc ledger frame books the user turn");
        assertTrue(door.frames().calls.indexOf(
                        door.frames().calls.stream()
                                .filter(call -> call.contains("document attachments")).findFirst().orElseThrow())
                        < door.frames().calls.indexOf("close:done"),
                "the doc ledger frame lands BEFORE the user row is sealed");
    }

    @Test
    void foreignProjectDocKeyIsRefusedByNameBeforeAnyLedgerRow() {
        Door door = door(new InMemoryConfigServiceStub(Map.of()));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.service().openRun(SESSION_ID, USER_ID, "跨项目文档", List.of(), List.of(),
                        false, null, docs("tp/8/chat-doc/202611/ffff6666-x.docx|x.docx")));
        assertTrue(refusal.getMessage().contains("tp/8/chat-doc/202611/ffff6666-x.docx"),
                "the refusal must name the offending storage key");
        assertEquals(List.of(), door.frames().calls,
                "a refused run leaves no half-written ledger row");
        assertEquals(List.of(), door.publisher().published, "a refused run never reaches the broker");
    }

    @Test
    void docCountOverSharedComposerCapNamesBothNumbers() {
        // cap single-sourced from ai.chat.image.max-attachments=2 (test stub),
        // no second number exists for docs.
        Door door = door(new InMemoryConfigServiceStub(Map.of(
                "ai.chat.image.max-attachments", "2")));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.service().openRun(SESSION_ID, USER_ID, "超量文档", List.of(), List.of(),
                        false, null,
                        docs("tp/7/chat-doc/202611/a1.docx|a", "tp/7/chat-doc/202611/a2.docx|b",
                                "tp/7/chat-doc/202611/a3.docx|c")));
        assertTrue(refusal.getMessage().contains("3") && refusal.getMessage().contains("2"),
                "the refusal names the shipped count and the cap");
    }

    @Test
    void oldShapePayloadStillOpensRunWithEmptyDocList() {
        Door door = door(new InMemoryConfigServiceStub(Map.of()));

        door.service().openRun(SESSION_ID, USER_ID, "纯文字问题", List.of(), List.of());

        AiChatRunMessage sent = door.onlyMessage();
        assertNotNull(sent);
        assertEquals(List.of(), sent.docAttachments(),
                "old-shape runs carry an empty canonical doc list, never null");
        assertEquals(List.of("open:user", "close:done", "open:assistant"), door.frames().calls,
                "no docs and no images = the exact old run shape, zero extra frame rows");
    }
}
