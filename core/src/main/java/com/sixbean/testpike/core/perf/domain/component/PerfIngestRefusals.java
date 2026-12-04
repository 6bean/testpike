package com.sixbean.testpike.core.perf.domain.component;

/**
 * Single-source refusal wording for the perf ingest doors under the R63
 * smart-guidance contract: metric-frame batch limits, per-frame field
 * validation, the intra-batch unique anchor, replay consistency against
 * stored rows, the event-stream row checks and the run-state gates. The
 * refusals surface on the perf run detail screen and back to the executor,
 * so every sentence echoes the offending value, names the protocol field or
 * the on-screen repair entry, and states the concrete next step.
 *
 * <p>Repair entries reuse the shared page-name constants defined once in
 * {@link PerfRunRefusals} (Perf Workbench page, Load Run Ledger page) so a
 * screen rename only has to be applied in one place.
 */
public final class PerfIngestRefusals {

    private PerfIngestRefusals() {
    }

    public static String batchTooLong(int submitted, int cap) {
        return "This metric-frame batch carries " + submitted + " frames, above the per-batch limit of "
                + cap + " frames (sized for a 2-hour second-by-second sample); split the upload so each batch"
                + " stays within " + cap + " frames, then report the frames again through the ingest endpoint";
    }

    public static String secondOffsetIllegal(int rowNo, long value) {
        return "Frame " + rowNo + " carries an illegal secondOffset= " + value
                + " -- second offsets are counted from 0 (examples: 0, 1, 2); correct the frame and resubmit,"
                + " stored rows can be verified by opening the run on the " + PerfRunRefusals.RUNS_ENTRY;
    }

    public static String errorRateIllegal(int rowNo, double value) {
        return "Frame " + rowNo + " carries errorRate= " + value + ", outside the accepted range -- the field is"
                + " a decimal between 0 and 1 (0 = no errors, 0.05 = a 5% error rate); convert the percentage to"
                + " a decimal and resubmit the frame";
    }

    public static String reqCountIllegal(int rowNo, long value) {
        return "Frame " + rowNo + " carries an illegal reqCount= " + value + " -- request counts cannot be"
                + " negative (example: 120); check the per-second request tally on the executor side, correct it"
                + " and resubmit";
    }

    public static String failExceedsRequest(int rowNo, long failCount, long reqCount) {
        return "Frame " + rowNo + " reports failCount= " + failCount + " above reqCount= " + reqCount
                + ", which is contradictory -- each frame should only tally the requests and failures of its own"
                + " second; fix the framing logic on the executor side and resubmit";
    }

    public static String durationSumIllegal(int rowNo, double value) {
        return "Frame " + rowNo + " carries an illegal durationSumMs= " + value + " -- the summed response time"
                + " in milliseconds cannot be negative (example: 8300); correct the value and resubmit";
    }

    public static String duplicateAnchorInBatch(int rowNo, long secondOffset, String stepKey) {
        return "Frame " + rowNo + " repeats the anchor secondOffset= " + secondOffset + " with step " + stepKey
                + " already used by an earlier frame in this batch -- the secondOffset+step pair must be unique"
                + " inside one batch; merge the duplicate frames into one and resubmit, or check the stored rows"
                + " on the " + PerfRunRefusals.RUNS_ENTRY + " to locate the mixed-up source";
    }

    public static String replayMismatch(int rowNo, long secondOffset, String stepKey,
                                        double storedValue, double submittedValue) {
        return "Frame " + rowNo + " (secondOffset= " + secondOffset + ", step " + stepKey + ") already stores"
                + " throughput " + storedValue + " while this submission carries " + submittedValue
                + " -- the replayed content does not match the stored row, which suggests a cross-run misfire"
                + " or a late report for an old second; confirm the runId points at this run (open the run on the"
                + " " + PerfRunRefusals.RUNS_ENTRY + ") and resubmit with the right id";
    }

    public static String eventKindBlank(int rowNo) {
        return "Event " + rowNo + " has a blank eventKind, so the event stream cannot be archived; fill in a"
                + " protocol-defined kind (examples: start, finish, error) and resubmit";
    }

    public static String eventOffsetIllegal(int rowNo, long value) {
        return "Event " + rowNo + " carries an illegal secondOffset= " + value
                + " -- second offsets are counted from 0; correct the value and resubmit";
    }

    public static String eventDetailTooLong(int rowNo, int length, int cap) {
        return "Event " + rowNo + " detail is " + length + " characters, above the per-event cap of " + cap
                + " characters for the detail field; summarize it on the executor side (e.g. keep the first error"
                + " line and drop repeated stack frames) before resubmitting";
    }

    public static String runNotFound(long runId, long projectId) {
        return "The perf run runId= " + runId + " does not exist or does not belong to project projectId= "
                + projectId + ", so the collected data cannot be stored; check on the "
                + PerfRunRefusals.RUNS_ENTRY + " whether the run belongs to this project, then resubmit with"
                + " the correct runId";
    }

    public static String runFinished(long runId) {
        return "The perf run runId= " + runId + " has already finished, so frames arriving after the load stopped"
                + " are no longer written into the curve data; to keep collecting, create a new run on the "
                + PerfRunRefusals.WORKBENCH_ENTRY + " and report against that new runId";
    }
}
