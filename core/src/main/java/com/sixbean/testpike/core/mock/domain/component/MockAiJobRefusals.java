package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the AI mock-drafting job plane under the
 * R63 smart-guidance contract: filing a job (blank prompt, unsupported draft
 * type, closed master/sub switches), the cassette-box and contract-version
 * binding doors, the confirm / ignore / preview write-back / draft read-back
 * transitions, and the consumer-facing status and dialect write-backs. Every
 * user-reachable refusal raised by those flows is phrased here so one L2 test
 * can pin the three elements (offending value echoed, on-screen repair entry
 * quoted, action word for the next step) without booting infrastructure, and
 * so the same sentence never lives in two call sites.
 *
 * <p>Refusals that surface as a standalone failure carry their stable
 * dictionary key plus the positional values the localized sentence
 * interpolates; the English sentence stays as the fallback so a client that
 * cannot render the key still reads a complete sentence.
 *
 * <p>The quoted literals must match the shipped English frontend wording:
 * the "File an AI drafting job" dialog with its "Application point (draft
 * type)" and "Requirement description (which endpoints, which behaviours)"
 * fields and its "File job" button, the "AI data enrichment · bulk filing"
 * dialog with its contract-version picker, the "AI drafting jobs" list with
 * its "AI draft" entry and "Ignore job" action, the Recording Replay page
 * with its "Open Box" / "Seal" actions, and the "System Configs" page.
 * Keep them in sync when the screens change.
 */
public final class MockAiJobRefusals {

    /** Repair entry quoted for every filing-dialog field. */
    public static final String DIALOG_ENTRY =
            "the \"File an AI drafting job\" dialog";

    /** Repair entry quoted for the job list behind status/ignore/read-back. */
    public static final String JOBS_ENTRY =
            "the \"AI drafting jobs\" list";

    /** Repair entry quoted for cassette-box doors. */
    public static final String RECORDING_ENTRY =
            "the \"Recording Replay\" page";

    /** Repair entry quoted for bulk-enrichment contract binding. */
    public static final String BULK_ENTRY =
            "the \"AI data enrichment · bulk filing\" dialog";

    /** Repair entry quoted for every switch / hot-key refusal. */
    public static final String CONFIGS_ENTRY =
            "the \"System Configs\" page";

    /** On-screen entry that files a fresh drafting job. */
    public static final String DRAFT_ENTRY =
            "\"AI draft\" button";

    private MockAiJobRefusals() {
    }

    public static ServiceException promptBlank() {
        String message = "\"Requirement description\" was left blank - a drafting job needs one sentence"
                + " describing the expected Mock behaviour (e.g. the order API returns 5001 on"
                + " timeout); type it into \"Requirement description (which endpoints, which"
                + " behaviours)\" in " + DIALOG_ENTRY + " and click \"File job\" again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.prompt_blank");
    }

    public static ServiceException jobTypeUnsupported(String jobType, String supportedList) {
        String message = "Draft type \"" + jobType + "\" is not a supported application point (this"
                + " release ships " + supportedList + "); pick one of them under \"Application"
                + " point (draft type)\" in " + DIALOG_ENTRY + " and file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.job_type_unsupported", jobType, supportedList);
    }

    public static ServiceException cassetteStrayBinding(String jobType) {
        String message = "A cassette box may only be bound by the record-summarize point - application"
                + " point \"" + jobType + "\" drafts from the prompt alone and needs no box;"
                + " clear the recording-box pick in " + DIALOG_ENTRY + " and file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_stray_binding", jobType);
    }

    public static ServiceException cassetteMissingForInduction() {
        String message = "Recording induction must name one sealed cassette box (recordingId): click"
                + " \"Seal\" on the running box in " + RECORDING_ENTRY + ", then reopen "
                + DIALOG_ENTRY + " and pick that sealed box";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_missing_for_induction");
    }

    public static ServiceException cassetteGone(long recordingId) {
        String message = "Cassette box " + recordingId + " no longer exists (it was deleted); pick a box"
                + " still listed in " + RECORDING_ENTRY + " and file the induction again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_gone", recordingId);
    }

    public static ServiceException cassetteForeignSpace(long recordingId) {
        String message = "Cassette box " + recordingId + " belongs to another Mock space - an induction"
                + " may only land rules in the space where the traffic was captured; switch to"
                + " that space in " + RECORDING_ENTRY + " or pick a box of the current space";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_foreign_space", recordingId);
    }

    public static ServiceException cassetteStillRecording(long recordingId) {
        String message = "Cassette box " + recordingId + " is still recording - its traffic keeps"
                + " changing, so an induction over it would not reproduce; click \"Seal\" on"
                + " that box in " + RECORDING_ENTRY + " and file the induction afterwards";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_still_recording", recordingId);
    }

    public static ServiceException cassetteEmpty(long recordingId) {
        String message = "Cassette box " + recordingId + " captured no traffic - there is nothing to"
                + " summarize; confirm the proxy really forwarded requests, click \"Open Box\""
                + " in " + RECORDING_ENTRY + " to record again, then seal it and file the"
                + " induction";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.cassette_empty", recordingId);
    }

    public static ServiceException specStrayBinding(String jobType) {
        String message = "A contract version row may only be bound by the spec-enrich point - application"
                + " point \"" + jobType + "\" drafts straight from the prompt; clear the"
                + " contract-version pick in " + DIALOG_ENTRY + " and file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.spec_stray_binding", jobType);
    }

    public static ServiceException specMissingForBulk() {
        String message = "A bulk enrichment job must name one parsed contract version (specId): pick"
                + " \"Contract version (parsed endpoint list of this project)\" in " + BULK_ENTRY
                + " (import one first when the list is empty) and file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.spec_missing_for_bulk");
    }

    public static ServiceException specGone(long specId, Integer code) {
        String message = "Contract version " + specId + " no longer exists (it was cleaned up); pick a"
                + " version still listed in " + BULK_ENTRY + " and file the bulk job again";
        return new ServiceException(message, code == null ? BizErrorCode.VALIDATION_ERROR : code)
                .withMessageKey("mock.ai_job.spec_gone", specId);
    }

    public static ServiceException specOverCap(int endpoints, int cap, String capKey) {
        String message = "This contract version covers " + endpoints + " endpoints, over the per-job cap"
                + " of " + cap + "; file several bulk jobs split by resource path (e.g. start"
                + " with the \"/orders\" endpoints), or raise " + capKey + " on "
                + CONFIGS_ENTRY + " (applies without a restart) and file again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.ai_job.spec_over_cap", endpoints, cap, capKey);
    }

    public static String gateClosed(String label, String key) {
        return label + " is currently off (config key " + key + ") - the job was refused and"
                + " nothing was queued; search " + key + " on " + CONFIGS_ENTRY + ", switch it"
                + " on, then submit again in " + DIALOG_ENTRY;
    }

    /** Audit-line hint raised beside every closed-gate refusal. */
    public static String gateAuditHint() {
        return "Turn this switch on on the System Configs page (AI mock family) and retry";
    }

    public static String confirmWrongStatus(String status) {
        return "Only a job awaiting review can be confirmed into the rule source (its current"
                + " status is \"" + status + "\") - AI drafts never enter the rule library"
                + " directly; if the job was ignored or already landed, file a new one with the"
                + " " + DRAFT_ENTRY;
    }

    public static String confirmEmptySelection() {
        return "Tick at least one draft row before confirming; to drop the whole batch click"
                + " \"Ignore job\" on its row in " + JOBS_ENTRY;
    }

    public static String ignoreTerminal(String status) {
        return "The job already sits in the terminal status \"" + status + "\", so ignoring it"
                + " was refused - sealed history stays intact; \"Ignore job\" applies only to"
                + " Queued / Generating / Awaiting-review jobs, refresh " + JOBS_ENTRY
                + " to see where it stands";
    }

    public static String whyQueuedToRun() {
        return "An AI job can only start executing from the queued state";
    }

    public static String whyRunToPreview() {
        return "An AI draft must be marked running before a preview can be written back - a"
                + " queued job that no consumer claimed cannot produce";
    }

    public static String whyRunToFail() {
        return "Only a running AI job can be marked failed - terminal history stays sealed";
    }

    /** Status echo appended to every transition-guard refusal. */
    public static String transitionSuffix(String current, String required) {
        return " (current status \"" + current + "\", the transition requires \"" + required
                + "\") - refresh " + JOBS_ENTRY + " to read the job's real status, then retry"
                + " this write-back";
    }

    public static String previewRefBlank() {
        return "The preview write-back carries no artifact reference - the drawer would render"
                + " a phantom draft; file this job again with the " + DRAFT_ENTRY + " so the"
                + " executor produces a real artifact and writes its address back";
    }

    public static String previewRefTooLong(int length, int max) {
        return "The write-back value is " + length + " characters, over the " + max
                + "-character limit - only the artifact address belongs in this column: upload"
                + " the full draft through the artifact grant, then write back just its address";
    }

    public static String failReasonFallback() {
        return "The model run failed (no concrete reason was supplied)";
    }

    public static String draftsNotReadable(String status) {
        return "The job has not produced a readable preview yet (current status \"" + status
                + "\"; readable statuses are preview and consumed) - open the draft drawer once"
                + " the job shows \"Awaiting review\" in " + JOBS_ENTRY;
    }

    public static String draftArtifactUnreadable(String ref) {
        return "The draft artifact \"" + ref + "\" cannot be read, so no draft rows can be"
                + " shown - file a fresh job with the " + DRAFT_ENTRY;
    }

    public static String draftArtifactUnparseable() {
        return "The draft artifact is not a valid JSON bundle, so no draft rows can be shown -"
                + " file a fresh job with the " + DRAFT_ENTRY;
    }

    public static String jobGone() {
        return "The AI drafting job no longer exists (it was deleted) - confirm it is still"
                + " listed in " + JOBS_ENTRY + "; for a new draft click the " + DRAFT_ENTRY
                + " and file again";
    }

    public static String payloadUnserializable() {
        return "The job payload failed to serialize - submit again in " + DIALOG_ENTRY
                + " after a moment; if it keeps failing, check the model service config on "
                + CONFIGS_ENTRY;
    }

    public static String unsupportedStatusWriteback(String status) {
        return "Status write-back target \"" + status + "\" is not supported - send one of"
                + " running, preview or failed in the write-back body (example shape:"
                + " \"status\": \"running\") and retry";
    }

    public static String unsupportedDialect(String format) {
        return "Export dialect \"" + format + "\" is not supported - re-export with"
                + " format=mockoon (Mockoon workspace document) or format=wiremock (WireMock"
                + " stub mappings), example: format=wiremock";
    }
}
