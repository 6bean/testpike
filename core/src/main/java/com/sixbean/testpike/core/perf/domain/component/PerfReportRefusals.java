package com.sixbean.testpike.core.perf.domain.component;

/**
 * Single-source on-screen wording for the perf report/compare/export doors and
 * the CI verdict phrases under the R63 smart-guidance contract: every sentence
 * echoes the offending value, names the repair entry path literally and keeps
 * the capability clause contiguous so existing assertions hold.
 *
 * <p>Report wording lives here (not inline in the service) for the same reason
 * the scenario doors route through {@link PerfScenarioRefusals}: the wording is
 * audited once, the entry names stay single-sourced (Perf Workbench page / Load
 * Run Ledger page constants) and the service keeps only the decision logic.
 */
public final class PerfReportRefusals {

    /** Repair entry for run-level doors (single source, R40). */
    private static final String RUNS = PerfRunRefusals.RUNS_ENTRY;

    /** Repair entry for scenario tuning doors (single source, R40). */
    private static final String WORKBENCH = PerfRunRefusals.WORKBENCH_ENTRY;

    private PerfReportRefusals() {
    }

    /** Compare door: runs share neither the scenario nor the DSL fingerprint. */
    public static String notComparable() {
        return "The two runs belong to different scenarios and their perf script definitions differ, so the "
                + "curves are not comparable -- tick two runs of the same scenario on the " + RUNS
                + " and start the comparison again, or align the steps/load/thresholds of the two scenarios on the "
                + WORKBENCH + " and press each one more time";
    }

    /** Gate verdict phrase: the run is VOID-marked, so no gate basis exists. */
    public static String voidedVerdict() {
        return "This perf run is marked VOID and voided runs never serve as a gate basis -- read the verdict "
                + "from a non-voided terminal run on the " + RUNS;
    }

    /** Gate verdict phrase: the run has not reached a terminal state yet. */
    public static String pendingVerdict() {
        return "The perf run has not finished yet (current status: running) -- watch it on the " + RUNS
                + " until it reaches a terminal state (finished / circuit-breaker stop / manual stop), then read "
                + "the gate verdict";
    }

    /** Export door: the requested format is outside the supported set. */
    public static String exportFormatUnsupported(String format) {
        return "Export format \"" + format + "\" is not supported (only pdf and html) -- open the run on the "
                + RUNS + ", enter its detail page, click Export Report and pick PDF or HTML instead";
    }

    /** Export door: the shared renderer failed to produce the PDF carrier. */
    public static String pdfExportFailed() {
        return "PDF export failed -- open the run on the " + RUNS + ", enter its detail page, click Export "
                + "Report and choose HTML to get the report now, then retry PDF later";
    }

    /** Report boundary note: the scenario discloses no driver ceiling. */
    public static String boundaryUndisclosed() {
        return "Driver ceiling not disclosed -- this report's traffic-light verdict only covers the tested "
                + "ceilings (the three threshold gates); the engine-side driver capability boundary stays unmarked";
    }

    /** Report boundary note: the driver ceiling is disclosed (value echoed). */
    public static String boundaryDisclosed(int driverLimit) {
        return "Driver ceiling disclosed: " + driverLimit + " -- values above it sit on the engine-side "
                + "capability boundary (driver ceiling), kept separate from the tested ceilings (threshold gates); "
                + "the traffic-light verdict only judges the tested ceilings";
    }
}
