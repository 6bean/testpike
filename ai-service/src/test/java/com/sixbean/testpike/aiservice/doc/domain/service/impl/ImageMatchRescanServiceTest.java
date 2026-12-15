package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.sixbean.testpike.aiservice.doc.domain.component.ImageMatchRescanScheduler;
import com.sixbean.testpike.aiservice.doc.domain.component.ImageTextSemanticMatcher;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Wiring contract of the semantic rescan leg (the retry the golden window
 * proved missing): every transcribed picture of every candidate document
 * must actually reach the matcher, a poisoned document must not stop the
 * rest of the sweep, and the cron switch must live only on the scheduler
 * wrapper (residency-cleanup precedent — the business body stays injectable
 * by every consumer). CoreGateway is an infrastructure mock (transport
 * isolation face, DocExtractReconcileTest precedent); real retrieval
 * behaviour is guarded at L4, never mocked here.
 */
class ImageMatchRescanServiceTest {

    private CoreGateway coreGateway;
    private ImageTextSemanticMatcher matcher;
    private ImageMatchRescanServiceImpl service;

    @BeforeEach
    void setUp() {
        coreGateway = mock(CoreGateway.class);
        matcher = mock(ImageTextSemanticMatcher.class);
        service = new ImageMatchRescanServiceImpl(coreGateway, matcher);
    }

    private static Map<String, Object> target(long imageId, String summary) {
        return Map.of("imageId", imageId, "summary", summary);
    }

    @Test
    void rescanSweepsEveryPendingPictureOfEveryCandidateDocument() {
        when(coreGateway.listImageMatchRescanCandidates(50)).thenReturn(List.of(
                Map.of("documentId", 11L, "projectId", 1L),
                Map.of("documentId", 12L, "projectId", 2L)));
        when(coreGateway.pendingImageMatchTargets(eq(11L), anyInt())).thenReturn(List.of(
                target(101, "card A"), target(102, "card B")));
        when(coreGateway.pendingImageMatchTargets(eq(12L), anyInt())).thenReturn(List.of(
                target(201, "card C"), target(202, "   ")));
        when(matcher.matchAndBook(anyLong(), anyLong(), anyLong(), any()))
                .thenReturn(Map.of("booked", 1, "belowFloor", 0, "alreadyBooked", 0, "rejected", 0));

        assertEquals(2, service.rescanOnce(50));
        verify(matcher).matchAndBook(11L, 1L, 101L, "card A");
        verify(matcher).matchAndBook(11L, 1L, 102L, "card B");
        verify(matcher).matchAndBook(12L, 2L, 201L, "card C");
        verify(matcher).matchAndBook(12L, 2L, 202L, "   ");
        verify(matcher, times(4)).matchAndBook(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void zeroReceiptAndOutagesNeverAbortTheRestOfTheSweep() {
        when(coreGateway.listImageMatchRescanCandidates(anyInt())).thenReturn(List.of(
                Map.of("documentId", 11L, "projectId", 1L),
                Map.of("documentId", 12L, "projectId", 2L)));
        when(coreGateway.pendingImageMatchTargets(eq(11L), anyInt()))
                .thenReturn(List.of(target(101, "card A")));
        when(coreGateway.pendingImageMatchTargets(eq(12L), anyInt()))
                .thenReturn(List.of(target(201, "card C")));
        when(matcher.matchAndBook(eq(11L), anyLong(), anyLong(), any()))
                .thenThrow(new RuntimeException("retrieval down"));
        when(matcher.matchAndBook(eq(12L), anyLong(), anyLong(), any()))
                .thenReturn(Map.of("booked", 0, "belowFloor", 1, "alreadyBooked", 0, "rejected", 0));

        assertEquals(1, service.rescanOnce(50),
                "the poisoned document is left for the next sweep, the rest still runs");
        verify(matcher).matchAndBook(eq(12L), eq(2L), eq(201L), eq("card C"));
    }

    @Test
    void sweepReportsAttemptCountsPerImageAndRetryPerFailedDocument() {
        when(coreGateway.listImageMatchRescanCandidates(50)).thenReturn(List.of(
                Map.of("documentId", 11L, "projectId", 1L),
                Map.of("documentId", 12L, "projectId", 2L)));
        when(coreGateway.pendingImageMatchTargets(eq(11L), anyInt())).thenReturn(List.of(
                target(101, "card A"), target(102, "card B")));
        when(coreGateway.pendingImageMatchTargets(eq(12L), anyInt())).thenReturn(List.of(
                target(201, "card C")));
        when(matcher.matchAndBook(eq(11L), anyLong(), anyLong(), any()))
                .thenThrow(new RuntimeException("retrieval down"));
        when(matcher.matchAndBook(eq(12L), anyLong(), anyLong(), any()))
                .thenReturn(Map.of("booked", 0, "belowFloor", 1, "alreadyBooked", 0, "rejected", 0));

        service.rescanOnce(50);
        verify(coreGateway).recordRescanAttemptsForPending(11L);
        verify(coreGateway).recordRescanAttempts(List.of(201L));
    }

    @Test
    void schedulingSwitchLivesOnlyOnTheSchedulerNotOnTheBusinessBody() {
        assertFalse(hasConditional(ImageMatchRescanServiceImpl.class),
                "the rescan body must stay injectable by every consumer");
        assertTrue(hasConditional(ImageMatchRescanScheduler.class),
                "the cron switch belongs to the scheduler wrapper");
    }

    private static boolean hasConditional(Class<?> type) {
        return type.isAnnotationPresent(
                org.springframework.boot.autoconfigure.condition.ConditionalOnProperty.class);
    }
}
