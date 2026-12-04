package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionFixtures.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Intent-selection replay contract: the golden pack is run through two sides
 * (two model routes or two assembler heads) and measured twice over - drift
 * digests answer "did the behaviour change", the shared judge answers "is each
 * side still right". A regression that makes both sides wrong must never read
 * as zero drift.
 */
class ToolSelectionReplayTest {

    private static ToolSelectionGoldenSample sample(long id, String utterance, String tool, String args) {
        return new ToolSelectionGoldenSample(id, utterance, tool, args == null ? null : json(args));
    }

    private static Function<ToolSelectionGoldenSample, ToolSelectionActual> side(long... notCalled) {
        List<Long> silent = java.util.Arrays.stream(notCalled).boxed().toList();
        return sample -> silent.contains(sample.id())
                ? new ToolSelectionActual(sample.id(), "", null)
                : new ToolSelectionActual(sample.id(), sample.expectedTool(), sample.expectedArguments());
    }

    @Test
    void bothSidesPerfectPassesEveryAxisWithNoDrift() {
        List<ToolSelectionGoldenSample> pack = List.of(
                sample(1L, "list the open defects", "apiAccess.catalog", "{\"kind\":\"defect\"}"),
                sample(2L, "thanks!", "", null));

        ToolSelectionReplayOutcome outcome =
                ToolSelectionReplay.run(pack, side(), side());

        assertEquals(2, outcome.sampleTotal());
        assertEquals(0, outcome.driftedCount());
        assertTrue(outcome.control().passed());
        assertTrue(outcome.candidate().passed());
        assertEquals(1.0d, outcome.control().toolAccuracy());
        assertEquals(1.0d, outcome.candidate().silenceHonesty());
        assertEquals(2, outcome.pairs().size());
        assertEquals(outcome.pairs().get(0).controlDigest(), outcome.pairs().get(0).candidateDigest());
        assertTrue(outcome.snapshotDigest().matches("[0-9a-f]{64}"));
    }

    @Test
    void candidateThatStopsCallingAToolDriftsAndLosesToolAccuracy() {
        List<ToolSelectionGoldenSample> pack = List.of(
                sample(1L, "list the open defects", "apiAccess.catalog", "{\"kind\":\"defect\"}"),
                sample(2L, "create a case", "case.create", "{\"title\":\"checkout\"}"));

        ToolSelectionReplayOutcome outcome =
                ToolSelectionReplay.run(pack, side(), side(2L));

        assertEquals(1, outcome.driftedCount());
        assertTrue(outcome.control().passed());
        assertFalse(outcome.candidate().passed());
        assertEquals(0.5d, outcome.candidate().toolAccuracy());
        assertEquals(ToolSelectionOutcome.NOT_SELECTED, outcome.candidate().misses().get(0).outcome());
        assertNotEquals(outcome.pairs().get(1).controlDigest(), outcome.pairs().get(1).candidateDigest());
    }

    @Test
    void bothSidesWrongTheSameWayReadsAsNoDriftButFailsBothReports() {
        List<ToolSelectionGoldenSample> pack =
                List.of(sample(1L, "list the open defects", "apiAccess.catalog", null));

        ToolSelectionReplayOutcome outcome = ToolSelectionReplay.run(pack, side(1L), side(1L));

        assertEquals(0, outcome.driftedCount());
        assertFalse(outcome.control().passed());
        assertFalse(outcome.candidate().passed());
    }

    @Test
    void numericArgumentsCompareByValueSoThreeAndThreePointZeroNeverDrift() {
        List<ToolSelectionGoldenSample> pack =
                List.of(sample(1L, "top three defects", "apiAccess.catalog", "{\"limit\":3}"));
        JsonNode twoDigit = json("{\"limit\":3.0}");

        ToolSelectionReplayOutcome outcome = ToolSelectionReplay.run(pack,
                sample -> new ToolSelectionActual(sample.id(), sample.expectedTool(), json("{\"limit\":3}")),
                sample -> new ToolSelectionActual(sample.id(), sample.expectedTool(), twoDigit));

        assertEquals(0, outcome.driftedCount());
        assertTrue(outcome.candidate().passed());
    }

    @Test
    void argumentFieldOrderIsNoiseForDrift() {
        List<ToolSelectionGoldenSample> pack =
                List.of(sample(1L, "open defects created today", "apiAccess.catalog",
                        "{\"kind\":\"defect\",\"state\":\"open\"}"));

        ToolSelectionReplayOutcome outcome = ToolSelectionReplay.run(pack,
                sample -> new ToolSelectionActual(sample.id(), sample.expectedTool(),
                        json("{\"kind\":\"defect\",\"state\":\"open\"}")),
                sample -> new ToolSelectionActual(sample.id(), sample.expectedTool(),
                        json("{\"state\":\"open\",\"kind\":\"defect\"}")));

        assertEquals(0, outcome.driftedCount());
        assertTrue(outcome.candidate().passed());
    }

    @Test
    void chattySideLosesSilenceHonestyAndDriftsAgainstTheSilentSide() {
        List<ToolSelectionGoldenSample> pack = List.of(sample(1L, "thanks!", "", null));

        ToolSelectionReplayOutcome outcome = ToolSelectionReplay.run(pack, side(),
                sample -> new ToolSelectionActual(sample.id(), "apiAccess.catalog", null));

        assertEquals(1, outcome.driftedCount());
        assertEquals(1.0d, outcome.control().silenceHonesty());
        assertEquals(0.0d, outcome.candidate().silenceHonesty());
        assertEquals(ToolSelectionOutcome.CALLED_WHEN_SILENT_REQUIRED,
                outcome.candidate().misses().get(0).outcome());
    }

    @Test
    void emptyPackIsRefusedInsteadOfScoringAsPass() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ToolSelectionReplay.run(List.of(), side(), side()));

        assertTrue(refusal.getMessage().contains("zero samples"));
    }

    @Test
    void packDigestPinsTheSamplesSoARowEditChangesIt() {
        List<ToolSelectionGoldenSample> before =
                List.of(sample(1L, "list the open defects", "apiAccess.catalog", null));
        List<ToolSelectionGoldenSample> after =
                List.of(sample(1L, "list the closed defects", "apiAccess.catalog", null));

        String beforeDigest = ToolSelectionReplay.run(before, side(), side()).snapshotDigest();
        String afterDigest = ToolSelectionReplay.run(after, side(), side()).snapshotDigest();

        assertNotEquals(beforeDigest, afterDigest);
    }
}
