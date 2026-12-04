package com.sixbean.testpike.core.perf.domain.component;

import java.util.Collection;
import java.util.List;

/**
 * Single-source refusal wording for the perf scenario save/update/delete doors
 * under the R63 smart-guidance contract: every sentence echoes the offending
 * submitted value, names the on-screen repair entry and keeps the capability
 * clause contiguous so existing assertions hold.
 *
 * <p>Scenario refusals live here (not inline in the service) for the same
 * reason the launch/finish doors route through {@link PerfRunRefusals} and
 * the receipt doors through PerfIngestRefusals: the wording is audited once,
 * the entry names stay single-sourced (Perf Workbench page / Load Run Ledger
 * page constants) and the service keeps only the decision logic.
 */
public final class PerfScenarioRefusals {

    /** Repair entry for scenario editing doors (single source, R40). */
    private static final String WORKBENCH = PerfRunRefusals.WORKBENCH_ENTRY;

    private PerfScenarioRefusals() {
    }

    /** Same-name door: project-scoped scenario names are unique. */
    public static String nameConflict() {
        return "A perf scenario with the same name already exists in this project -- rename it: open the "
                + WORKBENCH + ", click Edit on that row, change the scenario-name field and save, or rename it"
                + " in step 1 of the New Scenario wizard";
    }

    /** Read/update/delete door: the scenario row is gone or belongs elsewhere. */
    public static String scenarioGone() {
        return "The perf scenario does not exist or does not belong to this project -- go back to the "
                + WORKBENCH + ", refresh it and select a scenario again";
    }

    /** Delete door: running runs still pin the scenario (count echoed). */
    public static String deleteBlockedByRuns(long running) {
        return "This scenario still has " + running + " running perf runs -- stop them or wait until they"
                + " finish before deleting: open the " + WORKBENCH + ", click Run History on that row and"
                + " stop the in-progress runs, then retry";
    }

    /** Save door: the name field is blank. */
    public static String nameRequired() {
        return "The perf scenario name is required -- go to the New Scenario dialog, type the name into the"
                + " scenario-name field in step 1 and save";
    }

    /** Pressure-model door: the submitted model key is not in the supported set. */
    public static String unknownLoadModel(String model, String options) {
        return "Unknown load model \"" + model + "\" -- select a valid value in the load-model picker, options="
                + options;
    }

    /** Pressure-config door: a numeric parameter arrived non-positive. */
    public static String pressureParamNotPositive(String key) {
        return "Pressure parameter " + key + " must be an integer greater than 0 -- go to the load-model form"
                + " and change that parameter to a positive integer, e.g. 100";
    }

    /** Pressure-config door: required parameters are absent for the chosen model. */
    public static String missingPressureParams(String modelName, List<String> missing) {
        return modelName + " is missing required parameters: " + String.join(", ", missing)
                + " -- go to the load-model form, fill in those parameters and save";
    }

    /** RAMP semantics door: peak rate below the start rate never ramps. */
    public static String rampPeakBelowStart() {
        return "The peak RPS of a ramp-up curve must not be lower than the start RPS -- go to the load-model"
                + " step and set the peak-rate (RPS) field no lower than the start-rate (RPS) field";
    }

    /** SPIKE semantics door: a spike at/below the base rate is just constant load. */
    public static String spikePeakNotAboveBase() {
        return "The peak RPS of a spike curve must be higher than the base RPS, otherwise it behaves like"
                + " constant load -- go to the load-model step, set the peak-rate (RPS) field above the"
                + " base-rate (RPS) field and save";
    }

    /** Isolation-mode door: unknown spelling, allowed set echoed. */
    public static String unknownIsolationMode(String mode, Collection<String> allowed) {
        return "Unknown isolation mode \"" + mode + "\" -- select one in the isolation-mode picker,"
                + " allowed values=" + allowed;
    }

    /** Source door: a DSL scenario must not also carry a custom script body. */
    public static String dslCarriesScript() {
        return "A DSL-orchestrated scenario cannot also carry a custom script, switch the run content to a"
                + " custom-script scenario in the New Scenario dialog, or remove the steps in the"
                + " scenario-step list";
    }

    /** Driver-limit disclosure door: a disclosed value must be positive. */
    public static String driverLimitNotPositive() {
        return "The disclosed driver limit must be greater than 0 (leave it empty to skip disclosure) --"
                + " enter a positive integer in the driver-limit field or clear it";
    }

    /** Target-environment door: env absent or from another project. */
    public static String targetEnvMissing() {
        return "The target environment does not exist or does not belong to this project -- select a project"
                + " environment in the target-environment picker of the perf-target form";
    }

    /** Scheduling door: the switch is on but no cron expression is pinned. */
    public static String scheduleCronRequired() {
        return "A cron expression is required before enabling scheduled perf runs -- go to the scheduling"
                + " section and fill the cron field (6-field format: second minute hour day month weekday,"
                + " e.g. 0 30 2 * * * means daily at 02:30)";
    }

    /** Scheduling door: the override environment is foreign or gone. */
    public static String scheduleEnvMissing() {
        return "The scheduled-run environment does not exist or does not belong to this project -- select a"
                + " project environment in the scheduled-run environment picker of the scheduling section";
    }

    /** Data-pool door: an allocation policy without a bound dataset is inert. */
    public static String allocPolicyWithoutDataset() {
        return "A row-allocation policy cannot be declared without a bound CSV dataset -- pick a dataset in"
                + " the data-pool dropdown, or clear the row-allocation policy";
    }

    /** Data-pool door: the referenced dataset is foreign or gone. */
    public static String datasetMissing() {
        return "The perf dataset does not exist or does not belong to this project -- select a project dataset"
                + " in the data-pool dropdown, or upload a dataset on the " + WORKBENCH + " first";
    }

    /** Data-pool door: unknown allocation spelling, allowed set echoed. */
    public static String unknownRowAllocMode(String mode, Collection<String> allowed) {
        return "Unknown row-allocation policy \"" + mode + "\" -- select one in the row-allocation picker,"
                + " allowed values=" + allowed;
    }

    /** FIXED_VU semantics door: a closed pool needs an explicit stop condition. */
    public static String fixedVuEndConditionMissing() {
        return "A fixed user-pool run must declare an end condition, otherwise the load never stops on its"
                + " own -- fill in either the loop-count or the duration-seconds field in the load-model form";
    }

    /** LADDER semantics door: a non-positive increment never leaves the start rate. */
    public static String ladderNotPositive() {
        return "The per-step increment stepRps and the step count steps of a ladder run must be positive,"
                + " otherwise the load stays at the start rate forever -- go to the load-model form and"
                + " change stepRps and steps to integers greater than 0";
    }

    /** BUSINESS_CURVE semantics door: an hour weight must stay inside 0-100. */
    public static String curveWeightOutOfRange(String key, int weight) {
        return "Business-hours curve weight " + key + "=" + weight + " is outside 0-100 (enter a percent of"
                + " the peak RPS, e.g. 100 for the busiest hour) -- set that hour to a value between 0 and"
                + " 100 in the business-hours weight section (hours 0-23, percent of peak RPS)";
    }

    /** BUSINESS_CURVE semantics door: an all-zero curve would apply no load at all. */
    public static String curveAllZero() {
        return "A business-hours curve needs at least one hour (curve0-curve23) with weight greater than 0;"
                + " an all-zero curve applies no load -- set at least one hour to a value greater than 0 in"
                + " the business-hours weight section";
    }

    /** Login-policy door: unknown spelling, full option set echoed. */
    public static String unknownLoginPolicy(String raw) {
        return "Unknown login policy \"" + raw + "\" -- select a valid value in the login-policy picker,"
                + " options=PER_VUSER (default, each virtual user logs in separately)/SHARED (one login"
                + " shared for the whole run)/PER_SESSION_N (one login per N virtual users)";
    }

    /** Steps door: a scenario without a request step cannot apply any load. */
    public static String needsOneRequestStep() {
        return "A perf scenario needs at least one request step -- click Add Step in the scenario-step list"
                + " and save";
    }

    /** Steps door: the configured step-count ceiling names both values. */
    public static String tooManySteps(int count, int limit) {
        return "The perf scenario has too many steps: " + count + " steps, limit " + limit
                + " (change the system parameter perf.scenario.max-steps or split the scenario)";
    }

    /** SLA door: unknown threshold key, option set with units echoed. */
    public static String unknownSlaKey(String key, String options) {
        return "Unknown SLA threshold key \"" + key + "\" -- check the key name in the SLA-gate form and"
                + " retry, options=" + options
                + " (p95Ms in milliseconds / errorRate and breakerErrorRate as ratios 0-1 / minRps as the"
                + " minimum throughput)";
    }

    /** SLA door: a threshold must be a finite non-negative number. */
    public static String slaThresholdNegative(String key) {
        return "SLA threshold " + key + " must be a number greater than or equal to 0 (leaving it empty"
                + " disables that check) -- set it to a value of at least 0 in the SLA-gate step or clear"
                + " the key";
    }

    /** SLA door: ratio keys are entered as decimals, not percents. */
    public static String slaRatioOutOfRange(String key, double value) {
        return "SLA threshold " + key + "=" + value + " is outside the ratio range: enter it as a decimal"
                + " between 0 and 1 -- set that key to a 0-1 decimal in the SLA-gate form"
                + " (5% is entered as 0.05)";
    }

    /** Source door: unknown scenario-source spelling, allowed set echoed. */
    public static String unknownScenarioSource(String raw) {
        return "Unknown scenario source \"" + raw + "\" -- retry with a valid source value, e.g. CUSTOM"
                + " (custom script)/DSL (step orchestration)";
    }

    /** Engine door: unknown engine spelling, allowed set echoed. */
    public static String unknownPerfEngine(String raw, Collection<String> allowed) {
        return "Unknown perf engine \"" + raw + "\" -- select a valid value in the perf-engine picker,"
                + " options=" + allowed;
    }

    /** Custom-script door: the script body itself is missing. */
    public static String customScriptBodyMissing() {
        return "A custom-script scenario must provide script content -- open the New Scenario wizard on the "
                + WORKBENCH + ", paste the script into the custom-script editor and save";
    }

    /** Custom-script door: no engine is bound, allowed set echoed. */
    public static String customScriptEngineMissing(Collection<String> allowed) {
        return "A custom-script scenario must bind a perf engine -- select one in the perf-engine dropdown"
                + " of the New Scenario wizard on the " + WORKBENCH + " and save, options=" + allowed;
    }

    /** Custom-script door: script scenarios must not also orchestrate steps. */
    public static String customScriptWithSteps() {
        return "A custom-script scenario is driven by the script itself and cannot also orchestrate perf"
                + " steps -- switch back to a DSL scenario on the " + WORKBENCH + " to arrange steps in the"
                + " scenario-step table";
    }

    /** Custom-script door: the static scan found escaping lines, each named. */
    public static String customScriptScanFailed(String findings) {
        return "The custom script failed the static scan: " + findings + " -- change the named lines per"
                + " each scan finding, then save the scenario again on the " + WORKBENCH;
    }

    /** Storage door: the DSL payload could not be serialized (should not happen). */
    public static String dslSerializeFailed() {
        return "The scenario DSL failed to serialize -- save the scenario again; if it keeps failing, go to"
                + " the " + WORKBENCH + ", delete the scenario and recreate it";
    }
}
