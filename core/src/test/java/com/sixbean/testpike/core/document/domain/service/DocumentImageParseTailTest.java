package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionEventRow;
import com.sixbean.testpike.core.events.api.dto.TaskEventRunRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Revisit door contract of the image-document transcription process ledger
 * (tp_ai_task_event kind "doc-image-parse", job ref = document id, run token
 * = the parse generation token landed by the ai-service writer door).
 * Same posture as the channel-B spec tail: the ledger alone anchors runs, so
 * the implicit window resolves the newest run from the ledger and an
 * explicit token replays a historical attempt byte-identically. Pinned
 * behaviours: newest-run isolation for the implicit window, zero-drift match
 * between implicit and explicit-latest windows, no-skip no-dup historical
 * replay with cursor follow, per-run aggregation newest first with frame
 * counts and error flags, and honest empty answers for documents that never
 * started a transcription. Real slot database; fixture rows are self-created
 * and cleaned by job ref (no TRUNCATE of shipped tables, R37).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentImageParseTailTest {

    private static final String KIND = "doc-image-parse";

    @Autowired
    private DocumentExtractionTestRig rig;

    @AfterEach
    void cleanUpFixtures() {
        rig.purgeEventTail(KIND);
    }

    private void landParseEvents(long documentId, String token, int rows) {
        rig.landTaskEvents(KIND, documentId, token, rows,
                i -> i % 3 == 0 ? "error" : "step",
                "image parse event ");
    }

    @Test
    void implicitWindowStaysNewestRunWhenHistoryDoorIsWired() {
        long id = rig.freshEventAnchor();
        String oldToken = UUID.randomUUID().toString();
        String liveToken = UUID.randomUUID().toString();
        landParseEvents(id, oldToken, 5);
        landParseEvents(id, liveToken, 2);

        List<ExtractionEventRow> implicitWindow =
                rig.extractionService.imageParseEvents(id, 0L, 10);
        List<ExtractionEventRow> explicitWindow =
                rig.extractionService.imageParseEvents(id, 0L, 10, liveToken);
        assertEquals(2, implicitWindow.size(),
                "implicit window = newest run only, older runs stay out");
        assertEquals(implicitWindow.stream().map(ExtractionEventRow::cursor).toList(),
                explicitWindow.stream().map(ExtractionEventRow::cursor).toList(),
                "implicit and explicit-latest replays are byte-identical: zero drift");
    }

    @Test
    void explicitRunTokenReplaysHistoricalRunSameCursorNoSkipNoDup() {
        long id = rig.freshEventAnchor();
        String oldToken = UUID.randomUUID().toString();
        landParseEvents(id, oldToken, 12);
        landParseEvents(id, UUID.randomUUID().toString(), 2);

        List<ExtractionEventRow> first =
                rig.extractionService.imageParseEvents(id, 0L, 10, oldToken);
        assertEquals(10, first.size(),
                "explicit runToken replays the historical run, clamped to the window");
        assertEquals("image parse event 1", first.get(0).summary());
        List<ExtractionEventRow> again =
                rig.extractionService.imageParseEvents(id, 0L, 10, oldToken);
        assertEquals(first.stream().map(ExtractionEventRow::cursor).toList(),
                again.stream().map(ExtractionEventRow::cursor).toList(),
                "same run same cursor replays the identical window, no skip no dup");
        List<ExtractionEventRow> tail =
                rig.extractionService.imageParseEvents(id, first.get(9).cursor(), 10, oldToken);
        assertEquals(2, tail.size(), "follow window continues after the cursor, 2 rows left");
    }

    @Test
    void runHistoryDoorAggregatesNewestFirstWithCountsAndErrorFlags() {
        long id = rig.freshEventAnchor();
        String oldToken = UUID.randomUUID().toString();
        String liveToken = UUID.randomUUID().toString();
        landParseEvents(id, oldToken, 5);
        landParseEvents(id, liveToken, 2);

        List<TaskEventRunRow> runs = rig.extractionService.imageParseRuns(id, 10);
        assertEquals(2, runs.size(), "two landed runs fold into two history rows");
        TaskEventRunRow newest = runs.get(0);
        TaskEventRunRow older = runs.get(1);
        assertEquals(liveToken, newest.runToken(), "newest run sorts first");
        assertEquals(2, newest.eventCount());
        assertFalse(newest.hasError(), "newest run has no error-level frame");
        assertEquals(oldToken, older.runToken());
        assertEquals(5, older.eventCount());
        assertTrue(older.hasError(), "older run row 3 is an error-level frame");
        assertTrue(newest.firstAt() != null && newest.lastAt() != null
                        && newest.firstAt().length() >= 19,
                "run span timestamps are readable ISO strings");
    }

    @Test
    void unknownDocumentAnswersEmptyListsHonestly() {
        long id = rig.freshEventAnchor();
        assertTrue(rig.extractionService.imageParseRuns(id, 10).isEmpty(),
                "a document that never transcribed answers empty history, no error");
        assertTrue(rig.extractionService.imageParseEvents(id, 0L, 10).isEmpty(),
                "a document that never transcribed answers empty window, no error");
        assertTrue(rig.extractionService
                        .imageParseEvents(id, 0L, 10, UUID.randomUUID().toString())
                        .isEmpty(),
                "an unknown run token replays empty, no error");
    }
}
