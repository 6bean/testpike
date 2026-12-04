package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the booking seam: the ledger observes an analysis run but never
 * gates it. A refused booking answers no row and the caller keeps analysing; a
 * ledger write fault on sealing never escapes into the analysis path.
 */
class VisionRunRecorderTest {

    private VisionRunService service;
    private VisionRunRecorder recorder;

    @BeforeEach
    void setUp() {
        service = mock(VisionRunService.class);
        recorder = new VisionRunRecorder(service);
    }

    @Test
    void digestNamesTheExactMaterialAndIsStableAcrossCalls() {
        byte[] material = "picture-bytes-a".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String first = VisionRunRecorder.digest(material);
        assertEquals(64, first.length(), "a sha-256 hex digest is 64 characters");
        assertEquals(first, VisionRunRecorder.digest(material.clone()),
                "the same material must always answer the same digest");
        assertNotEquals(first, VisionRunRecorder.digest("picture-bytes-b"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "different material must answer a different digest");
    }

    @Test
    void bookedRunAnswersItsLedgerRowId() {
        when(service.open(any(VisionRunOpenRequest.class)))
                .thenReturn(view(42L, VisionRunLedger.STATUS_RUNNING));

        long rowId = recorder.begin("verbatim-transcript", "document-image", "77", "d1", "vision-x");

        assertEquals(42L, rowId, "a booked run must hand back its ledger row id");
        ArgumentCaptor<VisionRunOpenRequest> request = ArgumentCaptor.forClass(VisionRunOpenRequest.class);
        verify(service).open(request.capture());
        assertEquals("verbatim-transcript", request.getValue().feature());
        assertEquals("document-image", request.getValue().targetType());
        assertEquals("77", request.getValue().targetId());
        assertEquals("d1", request.getValue().inputDigest());
        assertEquals("vision-x", request.getValue().model());
    }

    @Test
    void refusedBookingAnswersNoRowSoTheAnalysisStillRuns() {
        when(service.open(any(VisionRunOpenRequest.class)))
                .thenReturn(VisionRunView.refused("verbatim-transcript", "document-image", "77",
                        VisionRunService.KEY_ALREADY_RUNNING, "a live run exists"));

        assertEquals(VisionRunRecorder.NO_ROW,
                recorder.begin("verbatim-transcript", "document-image", "77", "d1", "vision-x"),
                "a refused booking must not stop the caller; it answers the no-row token");
    }

    @Test
    void sealsSucceededWithTheBilledNumbers() {
        recorder.sealSucceeded(42L, "{\"sections\":[]}", 10, 20, 300);

        ArgumentCaptor<VisionRunFinishRequest> request =
                ArgumentCaptor.forClass(VisionRunFinishRequest.class);
        verify(service).finish(org.mockito.ArgumentMatchers.eq(42L), request.capture());
        assertEquals(VisionRunLedger.STATUS_SUCCEEDED, request.getValue().status());
        assertEquals("{\"sections\":[]}", request.getValue().outputJson());
        assertEquals(10, request.getValue().promptTokens());
        assertEquals(20, request.getValue().completionTokens());
        assertEquals(300, request.getValue().durationMs());
    }

    @Test
    void sealsFailedWithTheNamedReason() {
        recorder.sealFailed(42L, "vision.transcribe.failed", "provider timeout", 900);

        ArgumentCaptor<VisionRunFinishRequest> request =
                ArgumentCaptor.forClass(VisionRunFinishRequest.class);
        verify(service).finish(org.mockito.ArgumentMatchers.eq(42L), request.capture());
        assertEquals(VisionRunLedger.STATUS_FAILED, request.getValue().status());
        assertEquals("vision.transcribe.failed", request.getValue().errorKey());
        assertEquals("provider timeout", request.getValue().errorText());
        assertEquals(900, request.getValue().durationMs());
    }

    @Test
    void noRowTokenSealsNothing() {
        recorder.sealSucceeded(VisionRunRecorder.NO_ROW, "{}", 1, 2, 3);
        recorder.sealFailed(VisionRunRecorder.NO_ROW, "k", "t", 4);
        verify(service, never()).finish(anyLong(), any(VisionRunFinishRequest.class));
    }

    @Test
    void ledgerWriteFaultNeverEscapesIntoTheAnalysisPath() {
        when(service.finish(anyLong(), any(VisionRunFinishRequest.class)))
                .thenThrow(new IllegalStateException("ledger down"));

        assertDoesNotThrow(() -> recorder.sealSucceeded(42L, "{}", 1, 2, 3),
                "the ledger observes the run; a ledger fault must not discard the answer");
        assertDoesNotThrow(() -> recorder.sealFailed(42L, "k", "t", 4));
        assertDoesNotThrow(() -> recorder.begin(null, null, null, null, null),
                "a booking fault must fall back to the no-row token");
    }

    private static VisionRunView view(long id, String status) {
        return new VisionRunView(id, "verbatim-transcript", "document-image", "77", "d1", null,
                "vision-x", status, null, null, null, null, null, null, null, null);
    }
}
