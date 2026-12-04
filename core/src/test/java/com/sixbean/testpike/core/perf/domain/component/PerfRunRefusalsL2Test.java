package com.sixbean.testpike.core.perf.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R63 three-element contract for the perf run launch/finish/mark refusals:
 * every sentence echoes the offending submitted value, names the on-screen
 * repair entry and keeps the capability clause contiguous so existing
 * assertions on those fragments stay green.
 */
class PerfRunRefusalsL2Test {

    private static void assertGuided(String sentence, String echoedValue, String entry) {
        assertTrue(sentence.contains(echoedValue), "must echo value: " + sentence);
        assertTrue(sentence.contains(entry), "must name entry " + entry + ": " + sentence);
    }

    @Test
    void scenarioMissingEchoesIdAndKeepsCapabilityClause() {
        String s = PerfRunRefusals.scenarioMissing(8123);
        assertGuided(s, "8123", "Perf Workbench page");
        assertTrue(s.contains("does not exist or does not belong to this project"), s);
        assertTrue(s.contains("cannot be launched"), s);
    }

    @Test
    void envMissingEchoesEnvId() {
        String s = PerfRunRefusals.envMissing(507);
        assertGuided(s, "507", "Environment Settings page");
        assertTrue(s.contains("does not exist"), s);
    }

    @Test
    void envNotInProjectEchoesBothSides() {
        String s = PerfRunRefusals.envNotInProject(507, 33);
        assertGuided(s, "507", "Environment Settings page");
        assertTrue(s.contains("33"), s);
        assertTrue(s.contains("does not belong to this project"), s);
    }

    @Test
    void gateBlockedKeepsReasonAndPointsToWorkbench() {
        String s = PerfRunRefusals.gateBlocked("the target is a production domain and is not whitelisted");
        assertGuided(s, "production domain", "Perf Workbench page");
        assertTrue(s.contains("blocked by the safety gate"), s);
        assertTrue(s.contains("pre-launch check"), s);
    }

    @Test
    void durationCeilingEchoesDeclaredAndCeilingAndKey() {
        String s = PerfRunRefusals.durationCeiling("36.5", 24);
        assertTrue(s.contains("36.5") && s.contains("24"), s);
        assertTrue(s.contains("perf.max-duration-hours"), s);
        assertTrue(s.contains("System Settings page"), s);
    }

    @Test
    void unknownStatusEchoesValueAndListsOptions() {
        String s = PerfRunRefusals.unknownStatus(7);
        assertGuided(s, "7", "Load Run Ledger page");
        assertTrue(s.contains("Unknown run status"), s);
        assertTrue(s.contains("1 running / 2 finished / 3 circuit-break stopped / 4 manually stopped"), s);
    }

    @Test
    void statusNotTerminalEchoesSubmittedValue() {
        String s = PerfRunRefusals.statusNotTerminal(1);
        assertGuided(s, "1", "Load Run Ledger page");
        assertTrue(s.contains("only accepts terminal statuses"), s);
        assertTrue(s.contains("click Stop"), s);
    }

    @Test
    void finishNotFoundEchoesRunAndProject() {
        String s = PerfRunRefusals.finishNotFound(9001, 33);
        assertGuided(s, "9001", "Load Run Ledger page");
        assertTrue(s.contains("does not exist, does not belong to this project or has already finished"), s);
    }

    @Test
    void unknownMarkEchoesValueAndListsOptions() {
        String s = PerfRunRefusals.unknownMark("GOLD");
        assertGuided(s, "GOLD", "Load Run Ledger page");
        assertTrue(s.contains("GOLDEN / CANDIDATE / VOID"), s);
    }

    @Test
    void markNotFoundEchoesRunId() {
        String s = PerfRunRefusals.markNotFound(9002);
        assertGuided(s, "9002", "Load Run Ledger page");
        assertTrue(s.contains("does not exist or does not belong to this project"), s);
    }

    @Test
    void markWhileRunningEchoesRunAndStatus() {
        String s = PerfRunRefusals.markWhileRunning(9003, 1);
        assertTrue(s.contains("9003") && s.contains("1"), s);
        assertGuided(s, "9003", "Load Run Ledger page");
        assertTrue(s.contains("still running cannot be marked"), s);
    }

    @Test
    void snapshotUnserializableNamesNextStep() {
        String s = PerfRunRefusals.snapshotUnserializable();
        assertTrue(s.contains("could not be serialized"), s);
        assertTrue(s.contains("Perf Workbench page"), s);
        assertTrue(s.contains("pressure_config"), s);
    }

    @Test
    void adapterUnavailableCarriesKeyValueAndSupportedSet() {
        assertKey(PerfRunRefusals.adapterUnavailable("jmeter-x",
                        new java.util.LinkedHashSet<>(java.util.List.of("JMETER", "LOCUST"))),
                "perf.run.engine_no_adapter", "jmeter-x", "JMETER / LOCUST");
    }

    @Test
    void compileRejectedCarriesKeyAndCause() {
        assertKey(PerfRunRefusals.launchCompileRejected("step 3 has no target url", null),
                "perf.run.compile_rejected", "step 3 has no target url");
    }

    @Test
    void envelopeBrokenCarriesKeyAndCause() {
        assertKey(PerfRunRefusals.launchEnvelopeBroken("cycle detected"), "perf.run.envelope_broken",
                "cycle detected");
    }
}
