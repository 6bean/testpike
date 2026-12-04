package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.Set;

/**
 * Single-source refusal wording for the perf run launch/finish/mark doors
 * under the R63 smart-guidance contract: every sentence echoes the offending
 * submitted value, names the on-screen repair entry and keeps the capability
 * clause contiguous so existing assertions hold.
 *
 * <p>Entry names must match the shipped frontend wording (Perf Workbench
 * page, Load Run Ledger page, Environment Settings page, System Settings).
 * Keep them in sync when the screens change.
 */
public final class PerfRunRefusals {

    /** Repair entry quoted for launching or re-saving a scenario. */
    public static final String WORKBENCH_ENTRY = "Perf Workbench page";

    /** Repair entry quoted for stored runs, marks and status lookups. */
    public static final String RUNS_ENTRY = "Load Run Ledger page";

    /** Repair entry quoted for regenerating an AI-authored task card. */
    public static final String CHAT_ENTRY = "AI Chat dock";

    private PerfRunRefusals() {
    }

    public static String scenarioMissing(long scenarioId) {
        return "The perf scenario does not exist or does not belong to this project, so the run cannot be launched"
                + " (scenario id= " + scenarioId + "); go to the " + WORKBENCH_ENTRY
                + ", confirm the scenario belongs to the current project and launch again";
    }

    public static String envMissing(long envId) {
        return "The environment selected for the perf launch does not exist (environment id= " + envId
                + ") -- it may have been deleted; go to the Environment Settings page, select a valid target"
                + " environment and launch again";
    }

    public static String envNotInProject(long envId, long projectId) {
        return "The environment selected for the perf launch does not belong to this project (environment id= "
                + envId + ", current project id= " + projectId + "); cross-project load testing is refused --"
                + " switch the top-bar project to the one that owns the environment, or create/select an"
                + " environment for this project on the Environment Settings page";
    }

    public static String gateBlocked(String reason) {
        return "The perf run launch was blocked by the safety gate: " + reason
                + " -- fix the cause, then go to the " + WORKBENCH_ENTRY + " and launch again;"
                + " you can click the pre-launch check there to review each gate verdict";
    }

    public static String durationCeiling(String declaredHours, int ceilingHours) {
        return "The perf run launch exceeded the duration ceiling: declared " + declaredHours
                + " hours is above the current limit of " + ceilingHours
                + " hours (split long tests into several shorter runs); the ceiling is hot-updatable --"
                + " change perf.max-duration-hours on the System Settings page (effective immediately after saving)";
    }

    public static String unknownStatus(int status) {
        return "Unknown run status= " + status + "; accepted values: 1 running / 2 finished /"
                + " 3 circuit-break stopped / 4 manually stopped -- check the executor finish report or the"
                + " Stop action parameters on the " + RUNS_ENTRY + " and resubmit";
    }

    public static String statusNotTerminal(int status) {
        return "Finishing a run only accepts terminal statuses (2 finished / 3 circuit-break stopped /"
                + " 4 manually stopped); submitted status= " + status + " -- for a run that is still running"
                + " click Stop on the " + RUNS_ENTRY
                + " and let the executor record the terminal status first";
    }

    /** Dispatch door: the pinned run is invisible to the dispatching project. */
    public static String dispatchRunNotFound(long runId, long projectId) {
        return "The perf run to dispatch does not exist or does not belong to this project (runId= "
                + runId + ", project id= " + projectId + "); go to the " + RUNS_ENTRY
                + ", verify the run number and its owning project, then launch again";
    }

    /** Dispatch door: envelope kind is not the perf-run shape. */
    public static String envelopeKindInvalid(String kind) {
        return "The perf task envelope kind must be perf-run (submitted kind= " + kind
                + "); regenerate the perf task card in the " + CHAT_ENTRY
                + " or launch the run from the " + WORKBENCH_ENTRY + " (shape: kind=perf-run)";
    }

    /** Dispatch door: envelope carries no positive runId. */
    public static String envelopeRunIdMissing(long submittedRunId) {
        return "The perf task envelope carries no valid runId (submitted runId= "
                + submittedRunId + "); open the " + RUNS_ENTRY
                + " to confirm the run was launched, then resubmit (example: runId=1024)";
    }

    /** Dispatch door: engine value outside the supported set. */
    public static String engineInvalid(String engine) {
        return "The perf task engine is not a supported value (submitted engine= "
                + (engine.isEmpty() ? "empty" : engine) + "); accepted: "
                + String.join(" / ", PerfRunDispatchSupport.ENGINE_VALUES)
                + " -- regenerate the task card in the " + CHAT_ENTRY
                + " or pick one of these engines on the " + WORKBENCH_ENTRY + " and launch again";
    }

    /** Parse door: submitted action payload is blank. */
    public static String envelopeBlank() {
        return "The perf task envelope is empty; regenerate the perf task action in the "
                + CHAT_ENTRY + " and submit it (shape: a JSON envelope with kind=perf-run)";
    }

    /** Parse door: payload parses but is not a JSON object. */
    public static String envelopeNotObject() {
        return "The perf task envelope must be a JSON object; ask the AI to regenerate the"
                + " task card in the " + CHAT_ENTRY
                + " before executing (shape: {\"kind\":\"perf-run\"})";
    }

    /** Parse door: payload is not parsable JSON at all. */
    public static String envelopeUnparsable(String cause) {
        return "The perf task envelope is not valid JSON: " + cause
                + " -- ask the AI to regenerate the perf task action in the " + CHAT_ENTRY
                + " before executing (shape: a JSON object with kind=perf-run)";
    }

    public static String finishNotFound(long runId, long projectId) {
        return "The perf run does not exist, does not belong to this project or has already finished (runId= "
                + runId + ", project id= " + projectId + "); go to the " + RUNS_ENTRY
                + " and verify the run number and its owning project before retrying";
    }

    public static String unknownMark(String mark) {
        return "Unknown run mark= " + mark + "; accepted values: GOLDEN / CANDIDATE / VOID -- open the Mark"
                + " action on the " + RUNS_ENTRY + " and select one of the three";
    }

    public static String markNotFound(long runId) {
        return "The perf run does not exist or does not belong to this project (runId= " + runId
                + "); go to the " + RUNS_ENTRY + ", select the target run and mark it again";
    }

    public static String markWhileRunning(long runId, int status) {
        return "A perf run that is still running cannot be marked (runId= " + runId + ", current status= " + status
                + "); wait for a terminal status (finished / circuit-break stopped / manually stopped) before"
                + " marking -- the run status is visible on the " + RUNS_ENTRY;
    }

    /** Launcher door: the resolved engine has no adapter registered. */
    public static ServiceException adapterUnavailable(String engine, Set<String> supported) {
        String submitted = engine == null || engine.isEmpty() ? "empty" : engine;
        String supportedText = String.join(" / ", supported);
        String message = "The perf engine has no available adapter (submitted engine= " + submitted
                + "); supported values: " + supportedText + " - open the scenario edit on the "
                + WORKBENCH_ENTRY + ", set \"Perf Engine\" to one of these values, save and launch"
                + " again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.run.engine_no_adapter", submitted, supportedText);
    }

    /** Launcher door: the adapter refused the compiled scenario. */
    public static ServiceException launchCompileRejected(String reason, Integer code) {
        String message = "The perf run did not start: the scenario compile step refused it - "
                + reason + "; fix the steps in the scenario edit on the " + WORKBENCH_ENTRY
                + " as described, save and launch again";
        return new ServiceException(message,
                code == null ? BizErrorCode.VALIDATION_ERROR : code)
                .withMessageKey("perf.run.compile_rejected", reason);
    }

    /** Launcher door: the task envelope could not be assembled. */
    public static ServiceException launchEnvelopeBroken(String reason) {
        String message = "The perf run did not start: the task parameters could not be assembled - "
                + reason + "; launch the perf run again, and if it keeps failing check the scenario"
                + " configuration on the " + WORKBENCH_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.run.envelope_broken", reason);
    }

    public static String snapshotUnserializable() {
        return "The run snapshot could not be serialized; this launch was rolled back and no run record was"
                + " written -- check the scenario's pressure config (pressure_config) and step content for valid"
                + " data, re-save the scenario on the " + WORKBENCH_ENTRY + " and launch again";
    }
}
