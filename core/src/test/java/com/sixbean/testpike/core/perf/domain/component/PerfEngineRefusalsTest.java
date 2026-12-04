package com.sixbean.testpike.core.perf.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the load-test engine adapter and canary pre-flight
 * refusals: every sentence they can refuse with carries a stable dictionary key
 * plus the offending values as positional parameters, while the English
 * sentence stays as the fallback and still names those values.
 */
class PerfEngineRefusalsTest {

    @Test
    void binaryMissingCarriesEngineAndLocation() {
        assertKey(PerfEngineRefusals.binaryMissing("JMeter", "PATH and the configured path"),
                "perf.adapter.binary_missing", "JMeter", "PATH and the configured path");
        assertKey(PerfEngineRefusals.binaryMissing("k6", "PATH does not contain k6"),
                "perf.adapter.binary_missing", "k6", "PATH does not contain k6");
    }

    @Test
    void artifactUnreadableCarriesEngineAndArtifact() {
        assertKey(PerfEngineRefusals.artifactUnreadable("JMeter", "perf/7/plan.jmx"),
                "perf.adapter.artifact_unreadable", "JMeter", "perf/7/plan.jmx");
        assertKey(PerfEngineRefusals.artifactUnreadable("k6", "perf/8/run.js"),
                "perf.adapter.artifact_unreadable", "k6", "perf/8/run.js");
    }

    @Test
    void stepsMissingCarriesItsKey() {
        assertKey(PerfEngineRefusals.stepsMissing(), "perf.adapter.steps_missing");
    }

    @Test
    void httpStepsOnlyCarriesItsKey() {
        assertKey(PerfEngineRefusals.httpStepsOnly(), "perf.adapter.http_only");
    }

    @Test
    void rowAllocUnsupportedCarriesTheMode() {
        assertKey(PerfEngineRefusals.rowAllocUnsupported("SEQUENTIAL_EXCLUSIVE"),
                "perf.adapter.row_alloc_unsupported", "SEQUENTIAL_EXCLUSIVE");
        assertKey(PerfEngineRefusals.rowAllocUnsupported(null),
                "perf.adapter.row_alloc_unsupported", "(blank)");
    }

    @Test
    void datasetRowsShortCarriesDatasetRowsAndUsers() {
        assertKey(PerfEngineRefusals.datasetRowsShort(42L, 3, 10),
                "perf.adapter.dataset_rows_short", "42", "3", "10");
    }

    @Test
    void canaryBaseUrlMissingCarriesItsKey() {
        assertKey(PerfEngineRefusals.canaryBaseUrlMissing(), "perf.canary.base_url_missing");
    }

    @Test
    void canaryUnreachableCarriesHostAndProbes() {
        assertKey(PerfEngineRefusals.canaryUnreachable("pay.example.com", 4),
                "perf.canary.unreachable", "pay.example.com", "4");
    }

    @Test
    void canaryBaselineExceededCarriesMeasuredValues() {
        assertKey(PerfEngineRefusals.canaryBaselineExceeded("pay.example.com", 1800L, 800,
                        "perf.canary.baseline-p95-ms"),
                "perf.canary.baseline_exceeded", "pay.example.com", "1800", "800",
                "perf.canary.baseline-p95-ms");
    }

    @Test
    void canaryPrewarmFailedCarriesTheReason() {
        assertKey(PerfEngineRefusals.canaryPrewarmFailed("step url is blank"),
                "perf.canary.prewarm_failed", "step url is blank");
    }
}
