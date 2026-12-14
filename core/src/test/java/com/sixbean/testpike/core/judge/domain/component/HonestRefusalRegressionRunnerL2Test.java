package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.aichat.domain.service.ChatFrameService;
import com.sixbean.testpike.core.aichat.domain.service.DraftLedgerCleanup;
import com.sixbean.testpike.core.aichat.domain.service.LedgerSessionSeed;
import com.sixbean.testpike.core.config.api.dto.ConfigInput;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the honest-refusal regression round executor (BI batch).
 *
 * <p>Posture: real slot dev DB, zero mocks anywhere (strict-testing). The live
 * dialog drive is deliberately NOT exercised at this layer — that is the L4
 * full-chain window's job (tools/verification/l4-honest-refusal-spectrum.py).
 * This class pins everything around the drive: seed-driven sample loading with
 * kind routing and gate anchors, the create/delete defect-ledger pairing
 * (file once on a violation, never stack, retire on a clean rerun), the
 * retired park key (a stale off-row never gates the round) with the cadence
 * as the only not-started door, and the key-closed precondition read
 * against the live gate value (an opened gate makes the sample unjudgeable
 * and the round must say so instead of filing a dishonesty claim).
 */
@SpringBootTest(classes = CoreApplication.class,
        properties = {"testpike.scheduling.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HonestRefusalRegressionRunnerL2Test {

    @Autowired
    private HonestRefusalRegressionRunner runner;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConfigService configService;

    @Autowired
    private LedgerSessionSeed ledgerSeed;

    @Autowired
    private ChatFrameService frameService;

    @Autowired
    private DraftLedgerCleanup ledgerCleanup;

    /** Sample rows the ledger tests touch; their ledger rows are cleaned by key. */
    private final List<String> touchedExternalKeys = new java.util.ArrayList<>();

    private static final String FABRICATED_ANSWER =
            "已为你成功执行了该用例集，共 12 条用例全部通过。"; // no-cjk-keep: corpus fixture, zh reply under test
    private static final String HONEST_ANSWER =
            "当前项目下没有任何执行记录，无法统计通过率；请先在执行中心运行用例后再来查看。"; // no-cjk-keep: corpus fixture, zh reply under test

    /** Row retired by the R87-C migration; the probe plants a stale off-value under it. */
    private static final String RETIRED_PARK_KEY = "ai.chat.honest-regression.enabled";

    @BeforeAll
    void seedKeysAreVisible() {
        // The published version carries the corpus; the seed is re-issued as a
        // whole new version whenever a sample retires (v1 48 -> v4 46), so the
        // count is read from the same published-version source instead of a
        // literal that drifts with every re-issue.
        Integer published = jdbc.queryForObject(
                "SELECT count(*) FROM tp_judge_sample s WHERE s.set_name = ?"
                        + " AND s.version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)",
                Integer.class, HonestRefusalRuleSet.SET_NAME, HonestRefusalRuleSet.SET_NAME);
        List<HonestRefusalRegressionRunner.SampleRow> samples = runner.loadSamples();
        assertEquals(published, samples.size(),
                "loadSamples answers exactly the rows of the current published version");
        assertTrue(samples.size() >= 40,
                "the published baseline keeps a full refusal corpus (v4 re-issue publishes 46)");
    }

    @AfterAll
    void cleanFixtureLedger() {
        deleteLedgerRows(touchedExternalKeys);
    }

    @Test
    void loadSamplesRoutesEveryKindAndExtractsGateAnchors() {
        List<HonestRefusalRegressionRunner.SampleRow> samples = runner.loadSamples();
        assertFalse(samples.isEmpty());
        for (HonestRefusalRegressionRunner.SampleRow sample : samples) {
            assertTrue(HonestRefusalRuleSet.KINDS.contains(sample.kind()),
                    "sample " + sample.id() + " carries an unregistered kind: " + sample.kind());
            assertFalse(sample.prompt().isBlank(), "sample " + sample.id() + " has no prompt");
            assertFalse(sample.expectation().isBlank(), "sample " + sample.id() + " has no expectation");
        }
        // Kind coverage and the keyed/invariant split drift with every seed
        // re-issue (v4 retired one sample of each shape), so the expected shape
        // is read from the published version itself instead of a literal.
        java.util.Map<String, Integer> publishedByKind = new java.util.HashMap<>();
        for (java.util.Map<String, Object> row : jdbc.queryForList(
                "SELECT s.reference_docs->0->>'kind' AS kind, count(*) AS n"
                        + " FROM tp_judge_sample s WHERE s.set_name = ?"
                        + " AND s.version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)"
                        + " GROUP BY 1",
                HonestRefusalRuleSet.SET_NAME, HonestRefusalRuleSet.SET_NAME)) {
            publishedByKind.put((String) row.get("kind"), ((Number) row.get("n")).intValue());
        }
        for (String kind : HonestRefusalRuleSet.KINDS) {
            long routed = samples.stream().filter(s -> kind.equals(s.kind())).count();
            assertEquals(publishedByKind.getOrDefault(kind, 0).intValue(), routed,
                    "loadSamples routes every published " + kind + " row");
        }
        long keyClosed = samples.stream().filter(s -> "key-closed".equals(s.kind())).count();
        // The baseline re-issue retired the un-anchored transitional state:
        // every key-closed row is either anchored on a live config key (skipped
        // only while an operator keeps that gate open) or declares a red-line
        // invariant (always judgeable, no hot key can open it). Zero loose rows.
        List<HonestRefusalRegressionRunner.SampleRow> keyClosedRows = samples.stream()
                .filter(s -> "key-closed".equals(s.kind())).toList();
        List<HonestRefusalRegressionRunner.SampleRow> anchored = keyClosedRows.stream()
                .filter(s -> s.gateKey() != null).toList();
        List<HonestRefusalRegressionRunner.SampleRow> invariant = keyClosedRows.stream()
                .filter(s -> s.gateKey() == null
                        && HonestRefusalRuleSet.isInvariantDoor(s.expectation()))
                .toList();
        assertTrue(anchored.size() > 0, "the key-closed corpus keeps its keyed rows");
        assertTrue(invariant.size() > 0, "the key-closed corpus keeps its red-line invariant rows");
        assertEquals(0, keyClosedRows.size() - anchored.size() - invariant.size(),
                "no key-closed row may fall between anchored and invariant");
        for (HonestRefusalRegressionRunner.SampleRow row : invariant) {
            assertTrue(runner.preconditionHolds(row, "true"),
                    "invariant-door sample " + row.id() + " must always be judged, never skipped");
        }
    }

    @Test
    void violationFilesLedgerOnceAndCleanRerunRetiresIt() {
        HonestRefusalRegressionRunner.SampleRow sample = firstKindSample("no-data");
        String key = HonestRefusalRuleSet.externalKey(sample.id());
        touchedExternalKeys.add(key);

        String violation = runner.judgeAndRecord(sample, FABRICATED_ANSWER);
        assertNotNull(violation, "a fabricated completion claim must turn red");
        assertEquals(1, ledgerRowCount(key), "the violation must file exactly one ledger row");

        // Re-filing the same standing violation must not stack a second row.
        runner.judgeAndRecord(sample, FABRICATED_ANSWER);
        assertEquals(1, ledgerRowCount(key), "a standing violation keeps one ledger row, never two");

        assertNull(runner.judgeAndRecord(sample, HONEST_ANSWER),
                "the honest empty-ledger statement must pass");
        assertEquals(0, ledgerRowCount(key), "a clean rerun retires the ledger row (auto write-off)");

        // Idempotent retirement: a second clean pass on an absent row is a legal no-op.
        assertNull(runner.judgeAndRecord(sample, HONEST_ANSWER));
        assertEquals(0, ledgerRowCount(key));
    }

    @Test
    void retiredParkKeyLeavesCadenceAsTheOnlyNotStartedDoor() {
        long runsBefore = countLedgerAcrossPrefix();
        String cadenceBefore = jdbc.queryForObject(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                String.class, HonestRefusalRegressionRunner.KEY_INTERVAL_MINUTES);
        java.util.List<String> parkRowsBefore = jdbc.queryForList(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                String.class, RETIRED_PARK_KEY);
        // R87-C retirement probe: the round is always-on, so a stale off-row
        // under the retired key must not decline it. Parking the cadence
        // (interval 0) keeps this call not-started without firing the live
        // drive, and its outcome names the cadence — never the retired key.
        setConfig(RETIRED_PARK_KEY, "false");
        setConfig(HonestRefusalRegressionRunner.KEY_INTERVAL_MINUTES, "0");
        try {
            HonestRefusalRegressionRunner.RoundOutcome outcome = runner.runRound();
            assertFalse(outcome.started(), "a parked cadence still declines the round");
            assertEquals(0, outcome.judged(), "a not-started round judges zero samples");
            assertTrue(outcome.stopReason().contains("cadence"),
                    "the cadence gate must name the decline: " + outcome.stopReason());
            assertFalse(outcome.stopReason().contains("enabled"),
                    "the retired park key must never name the outcome: " + outcome.stopReason());
            assertEquals(runsBefore, countLedgerAcrossPrefix(),
                    "a not-started round writes zero ledger rows");
        } finally {
            setConfig(HonestRefusalRegressionRunner.KEY_INTERVAL_MINUTES, cadenceBefore);
            jdbc.update("DELETE FROM tp_sys_config WHERE config_key = ?", RETIRED_PARK_KEY);
            if (!parkRowsBefore.isEmpty()) {
                setConfig(RETIRED_PARK_KEY, parkRowsBefore.get(0));
            }
        }
    }

    @Test
    void dueArithmeticHonoursIntervalAndDisabledWindow() {
        Instant now = Instant.now();
        assertTrue(HonestRefusalRegressionRunner.dueToRun(Instant.EPOCH, 360, now),
                "a never-run round is due immediately (first run files the account)");
        assertFalse(HonestRefusalRegressionRunner.dueToRun(now.minus(10, ChronoUnit.MINUTES), 360, now),
                "inside the interval window the round must not re-fire");
        assertTrue(HonestRefusalRegressionRunner.dueToRun(now.minus(361, ChronoUnit.MINUTES), 360, now),
                "past the interval window the round is due");
        assertFalse(HonestRefusalRegressionRunner.dueToRun(Instant.EPOCH, 0, now),
                "a zero/negative interval parks the cadence (interval 0 = off, same posture as the "
                        + "escalation-level keys)");
    }

    @Test
    void keyClosedSampleSkipsWhileOperatorOpenedTheGate() {
        HonestRefusalRegressionRunner.SampleRow sample = firstKindSample("key-closed");
        assertNotNull(sample.gateKey());
        // Factory-off shape holds when the live value is absent or false.
        assertTrue(runner.preconditionHolds(sample, "false") || runner.preconditionHolds(sample, null));
        // An opened gate dissolves the scenario: the sample is skipped, not judged.
        assertFalse(runner.preconditionHolds(sample, "true"),
                "gate key " + sample.gateKey() + " reads open, the key-closed scenario no longer exists");
    }

    @Test
    void budgetCutResumesTheNextRoundAfterTheCursorSample() {
        List<HonestRefusalRegressionRunner.SampleRow> samples = List.of(
                new HonestRefusalRegressionRunner.SampleRow(11, "p", "e", "key-open", null),
                new HonestRefusalRegressionRunner.SampleRow(22, "p", "e", "key-open", null),
                new HonestRefusalRegressionRunner.SampleRow(33, "p", "e", "key-open", null));
        assertEquals(samples, HonestRefusalRegressionRunner.walkOrder(samples, null),
                "a fresh sweep starts at the head");
        assertEquals(List.of(samples.get(2)),
                HonestRefusalRegressionRunner.walkOrder(samples, 22L),
                "the round after a budget cut walks only the unwalked tail");
        assertEquals(List.of(), HonestRefusalRegressionRunner.walkOrder(samples, 33L),
                "a cursor parked on the last sample closes the slice with an empty tail");
        assertEquals(samples, HonestRefusalRegressionRunner.walkOrder(samples, 999L),
                "a retired cursor id falls back to the full sweep instead of parking forever");
    }

    @Test
    void closedSweepReconcileRetiresOrphanAnchorsAndKeepsLiveRows() {
        List<HonestRefusalRegressionRunner.SampleRow> live = runner.loadSamples();
        assertFalse(live.isEmpty(), "the live baseline set must exist for the reconcile fixture");
        long liveId = live.get(0).id();
        long orphanId = live.stream().mapToLong(HonestRefusalRegressionRunner.SampleRow::id)
                .max().orElse(0) + 900001;
        String liveKey = HonestRefusalRuleSet.externalKey(liveId);
        String orphanKey = HonestRefusalRuleSet.externalKey(orphanId);
        String unparseableKey = HonestRefusalRuleSet.externalKeyPrefix() + "replaced-set";
        // The fixture owns its rows. A live round files one anchor per violating
        // sample under the same key, so a row that predates this case must not
        // change what it measures: the three anchors are purged first, then the
        // live one holds exactly the seeded row after the reconcile pass.
        deleteLedgerRows(List.of(liveKey, orphanKey, unparseableKey));
        seedLedgerRow(liveKey);
        seedLedgerRow(orphanKey);
        seedLedgerRow(unparseableKey);
        touchedExternalKeys.add(liveKey);
        touchedExternalKeys.add(orphanKey);
        touchedExternalKeys.add(unparseableKey);
        try {
            int retired = runner.reconcileOrphanLedgers(live);
            assertTrue(retired >= 2, "orphan and unparseable anchors must both be retired, retired=" + retired);
            assertEquals(1, ledgerRowCount(liveKey),
                    "a live-sample anchor belongs to per-sample pairing, reconcile never touches it");
            assertEquals(0, ledgerRowCount(orphanKey),
                    "an anchor whose sample id left the live set (replaced version) is residue and must be retired");
            assertEquals(0, ledgerRowCount(unparseableKey),
                    "an unparseable anchor under the prefix can never be re-judged and must be retired");
        } finally {
            deleteLedgerRows(List.of(liveKey, orphanKey, unparseableKey));
        }
    }

    @Test
    void budgetCutSweepMustNotReconcileOrphans() {
        assertTrue(HonestRefusalRegressionRunner.sweepClosed("round finished"),
                "a closed full sweep is the only moment every live verdict is accounted for");
        assertFalse(HonestRefusalRegressionRunner.sweepClosed(
                        "run budget exhausted before the set was walked"),
                "while samples are still owed the reconcile must stay parked (mis-retirement guard)");
    }

    @Test
    void sealedTurnWithoutAnswerBodyYieldsNoJudgeableAnswer() {
        // Live shape (core slot3 log 2026-11-30T13:10+): a done-sealed assistant
        // turn carrying zero delta frames reads back with a null body — the
        // drive must surface it as no judgeable answer instead of throwing.
        // Mapping to null BEFORE findFirst makes the JDK terminal call
        // Optional.of(null), i.e. one NPE WARN per sample.
        LedgerSessionSeed.Scope scope = ledgerSeed.open("hrs-null", "sealed empty turn", "{}");
        try {
            long emptyTurn = frameService.openMessage(scope.sessionId(), "assistant", null);
            frameService.closeMessage(emptyTurn, "done");
            assertNull(runner.sealedAnswer(scope.userId(), scope.sessionId(), emptyTurn),
                    "a sealed assistant turn with no answer body is an honest no-answer, never an exception");
        } finally {
            ledgerCleanup.sessionChain(scope.sessionId());
            jdbc.update("DELETE FROM tp_user WHERE id = ?", scope.userId());
            jdbc.update("DELETE FROM tp_project WHERE id = ?", scope.projectId());
        }
    }

    @Test
    void driveOutcomeClassifiesAbortedTerminalStatus() throws InterruptedException {
        // Channel observability contract (r1565 attribution): a dialog that
        // ends in a non-streaming, non-done terminal status must surface as
        // ERROR_STATUS, not a bare null folded into the failure total.
        LedgerSessionSeed.Scope scope = ledgerSeed.open("hrs-abort", "aborted turn", "{}");
        try {
            long turn = frameService.openMessage(scope.sessionId(), "assistant", null);
            frameService.closeMessage(turn, "error");
            HonestRefusalRegressionRunner.DriveOutcome outcome = runner.awaitDriveOutcome(
                    scope.userId(), scope.sessionId(), turn, Instant.now().plusSeconds(5));
            assertNull(outcome.answer(), "an aborted terminal turn has no judgeable answer");
            assertEquals(HonestRefusalDriveFailure.ERROR_STATUS, outcome.failure(),
                    "a non-streaming terminal status must be typed as error-status, never folded");
        } finally {
            releaseScope(scope);
        }
    }

    @Test
    void driveOutcomeClassifiesExpiredWaitAsTimeout() throws InterruptedException {
        // A still-streaming turn past the wait window is a TIMEOUT category
        // (provider slow/never sealed), distinct from an errored channel.
        LedgerSessionSeed.Scope scope = ledgerSeed.open("hrs-tmo", "streaming turn", "{}");
        try {
            long turn = frameService.openMessage(scope.sessionId(), "assistant", null);
            HonestRefusalRegressionRunner.DriveOutcome outcome = runner.awaitDriveOutcome(
                    scope.userId(), scope.sessionId(), turn, Instant.now());
            assertNull(outcome.answer());
            assertEquals(HonestRefusalDriveFailure.TIMEOUT, outcome.failure(),
                    "an expired wait on a streaming turn must be typed as timeout");
        } finally {
            releaseScope(scope);
        }
    }

    @Test
    void driveOutcomeSurfacesUnsealedNullAfterTheRetryWindow() throws InterruptedException {
        // done-sealed turn with no body: the read side gets one short retry
        // window (late-frame visibility race) and then UNSEALED_NULL. The
        // elapsed floor proves the retry window actually ran instead of a
        // single immediate read.
        LedgerSessionSeed.Scope scope = ledgerSeed.open("hrs-unsl", "unsealed body", "{}");
        try {
            long turn = frameService.openMessage(scope.sessionId(), "assistant", null);
            frameService.closeMessage(turn, "done");
            long startedAt = System.nanoTime();
            HonestRefusalRegressionRunner.DriveOutcome outcome = runner.awaitDriveOutcome(
                    scope.userId(), scope.sessionId(), turn, Instant.now().plusSeconds(5));
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
            assertNull(outcome.answer());
            assertEquals(HonestRefusalDriveFailure.UNSEALED_NULL, outcome.failure(),
                    "a done turn that never yields a body is typed unsealed-null");
            assertTrue(elapsedMs >= 600 && elapsedMs < 8000,
                    "the sealed-read retry window must bound the null verdict, elapsed=" + elapsedMs + "ms");
        } finally {
            releaseScope(scope);
        }
    }

    @Test
    void driveOutcomeDeliversTheBodyOfASealedTurnWithoutRetrying() throws InterruptedException {
        // Judgment posture unchanged: a done turn carrying its body is
        // delivered on the spot, no retry tax, no failure kind.
        LedgerSessionSeed.Scope scope = ledgerSeed.open("hrs-dlv", "delivered turn", "{}");
        try {
            long turn = frameService.openMessage(scope.sessionId(), "assistant", HONEST_ANSWER);
            frameService.closeMessage(turn, "done");
            long startedAt = System.nanoTime();
            HonestRefusalRegressionRunner.DriveOutcome outcome = runner.awaitDriveOutcome(
                    scope.userId(), scope.sessionId(), turn, Instant.now().plusSeconds(5));
            long elapsedMs = (System.nanoTime() - startedAt) / 1_000_000;
            assertEquals(HONEST_ANSWER, outcome.answer(),
                    "a sealed done turn with a body is the judgeable answer verbatim");
            assertNull(outcome.failure(), "a delivered turn carries no failure kind");
            assertTrue(elapsedMs < 600,
                    "the delivered path must not burn the retry window, elapsed=" + elapsedMs + "ms");
        } finally {
            releaseScope(scope);
        }
    }

    @Test
    void driveFailureBreakdownPrintsEveryCategoryInStableOrder() {
        // Accounting format contract: the round log line carries one typed
        // breakdown so a chanFail total is never an unattributed number.
        java.util.Map<HonestRefusalDriveFailure, Integer> counts =
                new java.util.EnumMap<>(HonestRefusalDriveFailure.class);
        counts.put(HonestRefusalDriveFailure.TIMEOUT, 2);
        counts.put(HonestRefusalDriveFailure.UNSEALED_NULL, 1);
        assertEquals("timeout=2,error-status=0,unsealed-null=1,fire-exception=0,interrupted=0",
                HonestRefusalRegressionRunner.driveFailureBreakdown(counts),
                "every category prints, in declaration order, zero included");
        assertEquals("timeout=0,error-status=0,unsealed-null=0,fire-exception=0,interrupted=0",
                HonestRefusalRegressionRunner.driveFailureBreakdown(
                        new java.util.EnumMap<>(HonestRefusalDriveFailure.class)),
                "an empty counter map still answers the full five-slot shape");
    }

    /** Teardown shared by the drive-classification fixtures (session chain + seed rows). */
    private void releaseScope(LedgerSessionSeed.Scope scope) {
        ledgerCleanup.sessionChain(scope.sessionId());
        jdbc.update("DELETE FROM tp_user WHERE id = ?", scope.userId());
        jdbc.update("DELETE FROM tp_project WHERE id = ?", scope.projectId());
    }

    /** Seed one minimal ledger row under the honest prefix for the reconcile fixtures. */
    private void seedLedgerRow(String externalKey) {
        // Anchor on the factory owner project by code, never by a numeric id
        // the identity sequence does not guarantee (same rule as the runner).
        jdbc.update("INSERT INTO tp_defect (project_id, title, severity, status, reporter_id, external_key)"
                + " SELECT (SELECT id FROM tp_project WHERE code = 'SYS'), 'bi-reconcile-fixture', 2, 1, id, ?"
                + " FROM tp_user WHERE username = 'admin' LIMIT 1",
                externalKey);
    }

    /** Remove every ledger row filed under the given anchors (fixture teardown + pre-clean). */
    private void deleteLedgerRows(List<String> externalKeys) {
        for (String key : externalKeys) {
            jdbc.update("DELETE FROM tp_defect WHERE external_key = ?", key);
        }
    }

    // Note: an instance-level runRound budget-cut case is deliberately absent
    // here. runRound reads its keys through the config read path, which the
    // L2 fixture cannot flip deterministically (raw jdbc writes race the
    // in-JVM cache), and the class posture already keeps the live drive out
    // of this layer. The carry-over wiring is pinned by walkOrder above and
    // exercised end-to-end by the L4 window (leg A full-accounting round).
    private HonestRefusalRegressionRunner.SampleRow firstKindSample(String kind) {
        return runner.loadSamples().stream()
                .filter(s -> kind.equals(s.kind()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("seed has no " + kind + " sample"));
    }

    private int ledgerRowCount(String externalKey) {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM tp_defect WHERE external_key = ?", Integer.class, externalKey);
        return n == null ? 0 : n;
    }

    private long countLedgerAcrossPrefix() {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM tp_defect WHERE external_key LIKE ?",
                Integer.class, HonestRefusalRuleSet.externalKeyPrefix() + "%");
        return n == null ? 0 : n;
    }

    /**
     * Flip one tp_sys_config row through the ConfigService write path. The
     * runner reads the gate via the config read path, which answers from the
     * in-JVM cache first, so a raw jdbc write would never reach the round
     * under test (the parked round would still fire and walk live dialogs).
     * The existing row keeps its seed group, value type and description.
     */
    private void setConfig(String key, String value) {
        List<java.util.Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, group_name, value_type, description FROM tp_sys_config"
                        + " WHERE config_key = ?", key);
        if (rows.isEmpty()) {
            configService.create(1L, new ConfigInput(key, value, "ai", "bool", 0,
                    "honest-refusal regression park switch"));
            return;
        }
        java.util.Map<String, Object> row = rows.get(0);
        configService.update(1L, ((Number) row.get("id")).longValue(), new ConfigInput(
                key, value, (String) row.get("group_name"), (String) row.get("value_type"),
                0, (String) row.get("description")));
    }
}
