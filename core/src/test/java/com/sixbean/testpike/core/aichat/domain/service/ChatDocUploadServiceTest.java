package com.sixbean.testpike.core.aichat.domain.service;

import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.aichat.ChatDocAttachments;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.api.dto.ChatDocInfo;
import com.sixbean.testpike.core.executor.domain.component.StorageRouter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Chat document upload door . Real dev DB + real storage (no
 * mocks): the door must mint keys in exactly the canonical chat-doc shape
 * {@link ChatDocAttachments} accepts at the run door, extract text through
 * the shared registry, report the oversized verdict against the hot bound,
 * and refuse every malformed upload before a single object lands.
 */
@SpringBootTest(classes = com.sixbean.testpike.core.CoreApplication.class)
class ChatDocUploadServiceTest {

    @Autowired
    private ChatDocService chatDocService;
    @Autowired
    private StorageRouter storageRouter;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;

    @BeforeEach
    void seedProject() {
        String tail = String.valueOf(System.nanoTime() % 1_000_000_000_000L);
        projectId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1) RETURNING id",
                Long.class, "chat-doc-test-" + tail, "chatdoc-" + tail);
    }

    @AfterEach
    void cleanProject() {
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }

    @Test
    void uploadMintsCanonicalKeyStoresBytesAndReturnsExtractedCount() {
        byte[] md = "# 标题\n\n需求正文一段。".getBytes(StandardCharsets.UTF_8);
        ChatDocInfo info = chatDocService.upload(projectId, "需求说明.md", md);
        assertNotNull(info.objectKey());
        assertEquals("需求说明.md", info.fileName());
        assertEquals("markdown", info.fileType());
        assertFalse(info.oversized());
        assertEquals(new String(md, StandardCharsets.UTF_8).length(), info.textChars());
        // The run-door validator accepts the minted key unchanged.
        assertEquals(1, ChatDocAttachments.canonicalize(
                List.of(new ChatDocAttachment(info.objectKey(), info.fileName())), 8).size());
        assertEquals(projectId, ChatDocAttachments.projectIdOf(info.objectKey()));
        // Bytes really landed and read back through the same provider.
        assertTrue(storageRouter.systemProvider().exists(info.objectKey()));
        assertEquals(md.length, storageRouter.systemProvider().get(info.objectKey()).length);
        // The text read door returns the extracted text under the same project.
        String text = chatDocService.readText(projectId, info.objectKey());
        assertTrue(text.contains("需求正文"));
    }

    @Test
    void oversizedVerdictQuotesAgainstHotBound() {
        StringBuilder sb = new StringBuilder();
        // Just above the shipped default 8000 so the verdict flips.
        sb.append("x".repeat(ChatDocAttachments.DEFAULT_INLINE_MAX_CHARS + 10));
        ChatDocInfo info = chatDocService.upload(projectId, "big.txt",
                sb.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(info.oversized(), "text of " + info.textChars()
                + " chars must exceed the default inline bound");
        // The stored bytes are still readable (the detour path can register it).
        assertEquals(sb.length(), info.textChars());
    }

    @Test
    void imageTokenIsRefusedBackToThePictureDoor() {
        byte[] tiny = new byte[]{(byte) 0x89, 'P', 'N', 'G'};
        ServiceException ex = assertThrows(ServiceException.class,
                () -> chatDocService.upload(projectId, "shot.png", tiny));
        assertTrue(ex.getMessage().contains("image"), ex.getMessage());
    }

    @Test
    void unsupportedExtensionRefusesBeforeBytesLand() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> chatDocService.upload(projectId, "payload.exe",
                        "junk".getBytes(StandardCharsets.UTF_8)));
        assertTrue(ex.getMessage().contains("不支持的文件类型"), ex.getMessage());
    }

    @Test
    void readTextRefusesForeignProjectSlice() {
        byte[] md = "# t".getBytes(StandardCharsets.UTF_8);
        ChatDocInfo info = chatDocService.upload(projectId, "own.md", md);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> chatDocService.readText(projectId + 1, info.objectKey()));
        assertTrue(ex.getMessage().contains("another project"), ex.getMessage());
    }
}
