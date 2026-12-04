package com.sixbean.testpike.core.perf.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.support.RefusalGuidanceAssertions.assertContainsAll;

/**
 * R63 three-element contract for the perf ingest refusals: every sentence
 * echoes the offending submitted value, carries a concrete repair action and
 * names the on-screen entry (shared constants from {@link PerfRunRefusals})
 * or the protocol field, pinned without booting infrastructure.
 */
class PerfIngestRefusalsL2Test {

    @Test
    void echoesBatchSizeAndCapWhenFramesExceedLimit() {
        assertContainsAll(PerfIngestRefusals.batchTooLong(9000, 7200),
                "9000", "7200", "split the upload", "report the frames again");
    }

    @Test
    void echoesNegativeSecondOffsetAndNamesLedgerEntry() {
        assertContainsAll(PerfIngestRefusals.secondOffsetIllegal(3, -1),
                "3", "-1", "secondOffset", "resubmit", "Load Run Ledger page");
    }

    @Test
    void echoesOutOfRangeErrorRate() {
        assertContainsAll(PerfIngestRefusals.errorRateIllegal(2, 1.5),
                "2", "1.5", "errorRate", "resubmit");
    }

    @Test
    void echoesNegativeRequestCount() {
        assertContainsAll(PerfIngestRefusals.reqCountIllegal(4, -7),
                "4", "-7", "reqCount", "resubmit");
    }

    @Test
    void echoesBothCountsWhenFailExceedsRequest() {
        assertContainsAll(PerfIngestRefusals.failExceedsRequest(5, 9, 3),
                "5", "9", "3", "failCount", "reqCount", "resubmit");
    }

    @Test
    void echoesNegativeDurationSum() {
        assertContainsAll(PerfIngestRefusals.durationSumIllegal(6, -200),
                "6", "-200", "durationSumMs", "resubmit");
    }

    /** Step keys are user-submitted business content: the message must echo them verbatim, CJK included. */
    @Test
    void echoesAnchorOfDuplicatedFrameInBatch() {
        assertContainsAll(PerfIngestRefusals.duplicateAnchorInBatch(7, 42, "checkout"),
                "7", "42", "checkout", "resubmit", "Load Run Ledger page");
    }

    @Test
    void echoesBothThroughputsOnReplayMismatch() {
        assertContainsAll(PerfIngestRefusals.replayMismatch(8, 42, "checkout", 12.5, 30.0),
                "8", "42", "12.5", "30.0", "runId", "does not match", "resubmit");
    }

    @Test
    void namesEventKindFieldWhenBlank() {
        assertContainsAll(PerfIngestRefusals.eventKindBlank(1), "1", "eventKind", "resubmit");
    }

    @Test
    void echoesNegativeEventOffset() {
        assertContainsAll(PerfIngestRefusals.eventOffsetIllegal(2, -5), "2", "-5", "secondOffset", "resubmit");
    }

    @Test
    void echoesDetailLengthAgainstCap() {
        assertContainsAll(PerfIngestRefusals.eventDetailTooLong(3, 9000, 4000),
                "3", "9000", "4000", "resubmitting");
    }

    @Test
    void echoesRunAndProjectIdsWhenRunMissing() {
        assertContainsAll(PerfIngestRefusals.runNotFound(66L, 8L),
                "66", "8", "runId", "projectId", "Load Run Ledger page", "resubmit");
    }

    @Test
    void echoesRunIdAndWorkbenchEntryWhenRunAlreadyFinished() {
        assertContainsAll(PerfIngestRefusals.runFinished(66L), "66", "runId", "Perf Workbench page");
    }
}
