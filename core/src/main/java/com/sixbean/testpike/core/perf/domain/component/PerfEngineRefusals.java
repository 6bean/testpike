package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the load-test engine adapters (JMeter and
 * k6) and the canary pre-flight: a missing engine binary, an unreadable
 * compiled artifact, a scenario the adapter cannot compile, and the four
 * pre-flight launch refusals (missing base address, unreachable target, slow
 * baseline, failed compile pre-warm).
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the load-test
 * surfaces. Keep them in sync when the screens change.
 */
public final class PerfEngineRefusals {

    /** Workbench surface quoted by the repair paths. */
    private static final String WORKBENCH_ENTRY = "\"Perf Workbench\" scenario row";

    /** Environment editor quoted by the pre-flight repair paths. */
    private static final String ENV_ENTRY =
            "\"Project management\" -> \"Environment configuration\"";

    /** Configuration page quoted by the threshold repair path. */
    private static final String CONFIG_ENTRY = "\"System settings\"";

    private PerfEngineRefusals() {
    }

    public static ServiceException binaryMissing(String engine, String where) {
        String message = "The " + engine + " engine binary is missing (" + where
                + ") - install the engine on the executor machine and add it to PATH, or point"
                + " the engine path key under " + CONFIG_ENTRY + " at an executable file, then"
                + " retry the run from \"Perf run ledger\" (example: jmeter available on PATH);"
                + " do not silently substitute another engine";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.binary_missing", engine, where);
    }

    public static ServiceException artifactUnreadable(String engine, String artifact) {
        String message = "The " + engine + " run cannot start: the compiled artifact is missing or"
                + " unreadable (" + artifact + ") - reopen the scenario row under "
                + WORKBENCH_ENTRY + ", save the scenario again to trigger compilation, then"
                + " start the run (example: artifact key ds_42.json)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.artifact_unreadable", engine, artifact);
    }

    public static ServiceException stepsMissing() {
        String message = "The scenario has no request steps, so JMeter cannot render the JMX"
                + " artifact - open the scenario edit wizard under " + WORKBENCH_ENTRY
                + " and add at least one HTTP request row to the request steps table"
                + " (example: GET https://api.example.com/products)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.steps_missing");
    }

    public static ServiceException httpStepsOnly() {
        String message = "The JMeter engine can compile HTTP request steps only (a step without a"
                + " request path was found) - fill in the request path for every row in the request"
                + " steps table (example: https://api.example.com/products), or switch that"
                + " scenario to the UI scenario engine";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.http_only");
    }

    public static ServiceException rowAllocUnsupported(String allocMode) {
        String shown = allocMode == null || allocMode.isBlank() ? "(blank)" : allocMode;
        String message = "The row allocation mode " + shown + " needs an atomic row lease across"
                + " virtual users, which the k6 engine does not provide - run that scenario on the"
                + " Gatling engine, or change the row allocation mode to CYCLE/SEQUENTIAL under "
                + WORKBENCH_ENTRY + " (default key perf.dataset.row-alloc-mode lives under "
                + CONFIG_ENTRY + ")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.row_alloc_unsupported", shown);
    }

    public static ServiceException datasetRowsShort(long datasetId, int rows, int vus) {
        String message = "The exclusive data-pool slice is too small: dataset " + datasetId
                + " has " + rows + " rows, fewer than the " + vus + " virtual users the pressure"
                + " model allocates - add rows to the dataset under " + WORKBENCH_ENTRY
                + ", switch to the CYCLE polling mode, or lower the pressure settings, then retry"
                + " (example: 200 rows for 100 vus)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.adapter.dataset_rows_short",
                        String.valueOf(datasetId), String.valueOf(rows), String.valueOf(vus));
    }

    public static ServiceException canaryBaseUrlMissing() {
        String message = "The canary pre-flight cannot run: the environment has no base address -"
                + " open " + ENV_ENTRY + " and fill in the access address of that environment,"
                + " then retry (example: http://192.0.2.8:8080)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.canary.base_url_missing");
    }

    public static ServiceException canaryUnreachable(String host, int requests) {
        String message = "The canary pre-flight failed: target " + host + " did not answer any of"
                + " the " + requests + " low-load probes (address unreachable or port closed), so"
                + " this run was cancelled - check that the service is up and verify the access"
                + " address under " + ENV_ENTRY + ", then start the run again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.canary.unreachable", host, String.valueOf(requests));
    }

    public static ServiceException canaryBaselineExceeded(String host, long baselineP95Ms,
                                                         int ceilingMs, String thresholdKey) {
        String message = "The canary pre-flight failed: target " + host + " baseline p95="
                + baselineP95Ms + "ms exceeds the pre-flight ceiling " + ceilingMs + "ms, so this"
                + " run was cancelled - investigate the target environment performance first, and"
                + " adjust the " + thresholdKey + " key under " + CONFIG_ENTRY
                + " before starting the run again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.canary.baseline_exceeded", host,
                        String.valueOf(baselineP95Ms), String.valueOf(ceilingMs), thresholdKey);
    }

    public static ServiceException canaryPrewarmFailed(String reason) {
        String message = "The canary pre-flight failed: the Gatling compile pre-warm failed ("
                + reason + "), so this run was cancelled - open the scenario row under "
                + WORKBENCH_ENTRY + ", fix the cause in brackets with Edit, save the scenario"
                + " again, then start the run (example: fix the step path first)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("perf.canary.prewarm_failed", reason);
    }
}
