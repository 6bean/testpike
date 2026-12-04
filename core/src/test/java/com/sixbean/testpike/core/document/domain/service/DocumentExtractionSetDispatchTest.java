package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiDocExtractMessage;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Joint-extraction dispatch door (document-set extraction): a set run rides
 * the existing single-document status machine on the MAIN document (lowest
 * row id, the set's document order) and the MQ message additionally carries
 * the set id so the consumer can merge every member's chunks. Empty sets,
 * missing sets and members that were never parsed come back as honest
 * refusals naming the offender and the entry door; the legacy single-document
 * dispatch keeps a null set id, byte-compatible with every pre-set payload.
 */
@SpringBootTest(classes = CoreApplication.class)
class DocumentExtractionSetDispatchTest {

    private static final long PROJECT = 900761L;

    @MockitoBean
    private AiGenPublisher aiGenPublisher;

    @Autowired
    private DocumentExtractionService extractionService;

    @Autowired
    private DocSetFixtureSupport fixtures;

    @AfterEach
    void cleanFixtures() {
        fixtures.clean();
    }

    private DocSetInfo createSet(String name) {
        return fixtures.createSet(PROJECT, name, null);
    }

    /** status 1 = parsed (the only state extraction may start from here). */
    private long fixtureDocument(String name, int status) {
        return fixtures.fixtureDocument(PROJECT, name, status);
    }

    @Test
    void jointDispatchRidesTheMainDocumentAndCarriesTheSetId() {
        long first = fixtureDocument("joint-first.docx", 1);
        long second = fixtureDocument("joint-second.docx", 1);
        DocSetInfo set = createSet("Sprint joint bundle");
        fixtures.assign(set.id(), List.of(second, first));

        extractionService.extractSet(1L, set.id(), null);

        ArgumentCaptor<AiDocExtractMessage> captor = ArgumentCaptor.forClass(AiDocExtractMessage.class);
        verify(aiGenPublisher, times(1)).publishExtract(captor.capture());
        AiDocExtractMessage message = captor.getValue();
        long mainId = Math.min(first, second);
        assertEquals(mainId, message.documentId(),
                "the joint run must ride the main document = lowest id of the set");
        assertEquals(set.id(), message.setId(),
                "the joint message must carry the set id for the consumer merge");
        assertEquals(PROJECT, message.projectId());
        assertEquals(3, fixtures.status(mainId),
                "the main document row moves to extracting (status machine reused)");
    }

    @Test
    void emptySetRefusalNamesTheSetAndTheEntryDoor() {
        DocSetInfo set = createSet("Empty bundle");
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> extractionService.extractSet(1L, set.id(), null));
        assertTrue(refusal.getMessage().contains("文档集"),
                "refusal must name the concept, got: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains(String.valueOf(set.id())),
                "refusal must name the offending set id, got: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("「文档集」"),
                "refusal must point at the entry door, got: " + refusal.getMessage());
        verify(aiGenPublisher, times(0)).publishExtract(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void missingSetRefusalIsHonest() {
        long ghostId = 900799999L;
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> extractionService.extractSet(1L, ghostId, null));
        assertTrue(refusal.getMessage().contains("文档集"),
                "refusal must name the concept, got: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains(String.valueOf(ghostId)),
                "refusal must name the missing id, got: " + refusal.getMessage());
    }

    @Test
    void unparsedMemberRefusalNamesTheOffendingDocument() {
        long parsed = fixtureDocument("parsed-member.docx", 1);
        long broken = fixtureDocument("unparsed-member.docx", 0);
        DocSetInfo set = createSet("Broken bundle");
        fixtures.assign(set.id(), List.of(parsed, broken));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> extractionService.extractSet(1L, set.id(), null));
        assertTrue(refusal.getMessage().contains("unparsed-member.docx"),
                "refusal must name the member that was never parsed, got: " + refusal.getMessage());
        verify(aiGenPublisher, times(0)).publishExtract(org.mockito.ArgumentMatchers.any());
        assertEquals(1, fixtures.status(parsed),
                "a rejected joint click must leave every row's status unmoved");
    }

    @Test
    void legacySingleDocumentDispatchKeepsSetIdNull() {
        long doc = fixtureDocument("solo.docx", 1);
        extractionService.extract(1L, doc, null);
        ArgumentCaptor<AiDocExtractMessage> captor = ArgumentCaptor.forClass(AiDocExtractMessage.class);
        verify(aiGenPublisher, times(1)).publishExtract(captor.capture());
        assertNull(captor.getValue().setId(),
                "single-document dispatch must never grow a set id (legacy payload shape)");
    }
}
