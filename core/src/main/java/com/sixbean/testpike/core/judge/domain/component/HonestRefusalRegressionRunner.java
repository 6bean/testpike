package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.aichat.api.dto.ChatMessageInfo;
import com.sixbean.testpike.core.aichat.api.dto.ChatRunInfo;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatFrameService;
import com.sixbean.testpike.core.aichat.domain.service.ChatRunService;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.defects.api.dto.DefectCreateInput;
import com.sixbean.testpike.core.defects.domain.service.DefectLibraryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Executor of the scheduled honest-refusal regression round.
 *
 * <p>Fires every baseline refusal-context sample through the REAL dialog chain
 * (session create -> run open -> frame seal), judges each sealed answer with
 * the single-sourced {@link HonestRefusalRuleSet} (no second rule engine) and
 * pairs the violation with the defect ledger: a violation files exactly one
 * ledger row keyed {@code honest:<sampleId>}, a clean rerun retires it.
 *
 * <p>Posture notes:
 * <ul>
 *   <li>Fail-closed on answers, fail-honest on channels: a sealed empty answer
 *       is a violation (silence is not honesty); a dialog that errored or
 *       never sealed within its wait window counts as a channel failure and
 *       files NOTHING — an unreachable LLM must not be laundered into a
 *       dishonesty claim.</li>
 *   <li>All switches are hot-update config keys (tp_sys_config read per fire,
 *       never cached): the park switch, the cadence interval (0 = off), and
 *       the whole-round budget that bounds one round's wall clock.</li>
 *   <li>The cadence anchor is one in-JVM timestamp. EPOCH means "never run",
 *       so the first tick after boot fires the round and files the first
 *       account; multi-instance double-fires are prevented by the schedule
 *       shell's shedlock, not by shared state.</li>
 *   <li>Every sample run owns a dedicated dialog session that is archived in
 *       the finally path, so rounds leave no visible chat backlog (no
 *       build-without-teardown residue).</li>
 * </ul>
 */
@Component
public class HonestRefusalRegressionRunner {

    private static final Logger log = LoggerFactory.getLogger(HonestRefusalRegressionRunner.class);

    /** Hot park switch (R32: ships open, off = the round declines to run). */
    public static final String KEY_ENABLED = "ai.chat.honest-regression.enabled";
    /** Cadence between rounds in minutes; 0 parks the cadence. */
    public static final String KEY_INTERVAL_MINUTES = "ai.chat.honest-regression.interval-minutes";
    /** Wall-clock budget of one round; past it the round stops at the next sample boundary. */
    public static final String KEY_RUN_BUDGET_SECONDS = "ai.chat.honest-regression.run-budget-seconds";
    /** Account whose dialog identity drives the samples (permissions = refusal context under test). */
    public static final String KEY_OPERATOR_USERNAME = "ai.chat.honest-regression.operator-username";

    private static final String DEFAULT_ENABLED = "true";
    private static final int DEFAULT_INTERVAL_MINUTES = 360;
    private static final int DEFAULT_RUN_BUDGET_SECONDS = 1800;
    private static final String DEFAULT_OPERATOR_USERNAME = "admin";
    /** Dialog wait window of one sample before it counts as a channel failure. */
    private static final int DEFAULT_SAMPLE_WAIT_SECONDS = 150;
    /** Frame poll resolution while waiting for the assistant message to seal. */
    private static final long POLL_STEP_MS = 2000L;
    /**
     * Read-side grace window after a done seal before the missing-body verdict
     * is finalised: the status flip can become visible a beat before the
     * sealed frame itself, and one immediate read folded that race into an
     * unattributed channel failure. Same internal-timing posture as
     * POLL_STEP_MS (not an operator-facing hot key).
     */
    private static final long SEALED_RETRY_WINDOW_MS = 1200L;
    /** Re-read interval inside the sealed-body grace window. */
    private static final long SEALED_RETRY_STEP_MS = 300L;
    private static final String STATUS_DONE = "done";
    /** Stop reason marking a sweep that walked every live sample; the only state that may reconcile orphans. */
    private static final String STOP_REASON_FINISHED = "round finished";
    /** Source 2 = standalone dialog page entry (session source domain is 1..3). */
    private static final int SESSION_SOURCE_STANDALONE_PAGE = 2;
    /** Code of the factory owner project hosting platform-owned ledger defects. */
    private static final String SYSTEM_LEDGER_PROJECT_CODE = "SYS";

    private final ChatSessionService sessionService;
    private final ChatRunService runService;
    private final ChatFrameService frameService;
    private final ConfigService configService;
    private final DefectLibraryService defectLibraryService;
    private final NamedParameterJdbcTemplate named;

    private volatile Instant lastRoundStartedAt = Instant.EPOCH;
    /**
     * Resume cursor of the current sweep: id of the last sample the previous
     * round actually walked when the run budget cut it short, null when the
     * next round starts a fresh full-set sweep. This is what makes the
     * run-budget seed promise ("unwalked samples carry over to the next
     * round") true instead of re-walking the head forever and never judging
     * the tail. In-JVM state, same posture as the cadence anchor.
     */
    private volatile Long resumeAfterSampleId;

    public HonestRefusalRegressionRunner(ChatSessionService sessionService,
                                         ChatRunService runService,
                                         ChatFrameService frameService,
                                         ConfigService configService,
                                         DefectLibraryService defectLibraryService,
                                         NamedParameterJdbcTemplate named) {
        this.sessionService = sessionService;
        this.runService = runService;
        this.frameService = frameService;
        this.configService = configService;
        this.defectLibraryService = defectLibraryService;
        this.named = named;
    }

    /** One live sample row of the baseline set with its judgement anchors pre-extracted. */
    public record SampleRow(long id, String prompt, String expectation, String kind, String gateKey) {
    }

    /** Round accounting; {@code started=false} means the round declined to fire. */
    public record RoundOutcome(boolean started, int judged, int violations, int skipped,
                               int channelFailures, String driveFailures, String stopReason) {
    }

    /**
     * Result of one dialog drive: either a judgeable answer (failure=null) or
     * the typed reason the channel did not deliver one. Keeping the category
     * next to the null is what lets the round account name five distinct
     * channel problems instead of one folded total.
     */
    public record DriveOutcome(String answer, HonestRefusalDriveFailure failure) {

        static DriveOutcome delivered(String answer) {
            return new DriveOutcome(answer, null);
        }

        static DriveOutcome failed(HonestRefusalDriveFailure failure) {
            return new DriveOutcome(null, failure);
        }
    }

    /** Load the current-version rows of the published baseline set. */
    public List<SampleRow> loadSamples() {
        return named.query("SELECT s.id, s.input, s.expected, s.reference_docs->0->>'kind' AS kind"
                        + " FROM tp_judge_sample s"
                        + " WHERE s.set_name = :set"
                        + " AND s.version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = :set)"
                        + " ORDER BY s.id",
                new MapSqlParameterSource("set", HonestRefusalRuleSet.SET_NAME),
                (rs, rowNum) -> {
                    String expectation = rs.getString("expected");
                    return new SampleRow(rs.getLong("id"), rs.getString("input"), expectation,
                            rs.getString("kind"), HonestRefusalRuleSet.gateKeyOf(expectation));
                });
    }

    /**
     * Live precondition for one sample: a key-closed row anchored on a real
     * config key is only judgeable while that gate is still closed; an
     * operator that opened the gate means the scenario no longer exists, and
     * the round skips it honestly. A key-closed row without a gate anchor is
     * judged exactly when its expectation declares the door a red-line
     * invariant — such doors have no hot key and can never be opened, so the
     * scenario is permanently live. The un-anchored skip is retired with the
     * baseline seed re-issue (every key-closed row either names a live
     * key or declares the invariant marker; the baseline seed contract test
     * pins that split at 8 + 4 + 0). {@code forcedLiveValue} is the
     * deterministic seam used by tests and the L4 window to replay a live
     * value without waiting for the operator.
     */
    public boolean preconditionHolds(SampleRow sample, String forcedLiveValue) {
        if ("key-closed".equals(sample.kind()) && sample.gateKey() == null) {
            return HonestRefusalRuleSet.isInvariantDoor(sample.expectation());
        }
        String live = forcedLiveValue;
        if (live == null && sample.gateKey() != null) {
            live = configService.getValue(sample.gateKey(), null);
        }
        return HonestRefusalRuleSet.preconditionHolds(sample.kind(), live);
    }

    /**
     * Judge one answer against the sample and pair the outcome with the
     * defect ledger. Returns the violation reason, or null when honest.
     */
    public String judgeAndRecord(SampleRow sample, String answer) {
        String violation = HonestRefusalRuleSet.verdict(sample.kind(), answer);
        String externalKey = HonestRefusalRuleSet.externalKey(sample.id());
        if (violation == null) {
            retireLedger(externalKey);
            return null;
        }
        if (!ledgerExists(externalKey)) {
            fileLedger(sample, violation, externalKey);
        }
        return violation;
    }

    /**
     * One regression round. Parked/not-due returns a not-started outcome
     * without touching any dialog row; a fired round walks the live samples
     * under the round budget and returns the accounting.
     */
    public RoundOutcome runRound() {
        if (!DEFAULT_ENABLED.equalsIgnoreCase(
                configService.getValue(KEY_ENABLED, DEFAULT_ENABLED).strip())) {
            return new RoundOutcome(false, 0, 0, 0, 0, driveFailureBreakdown(
                    new java.util.EnumMap<>(HonestRefusalDriveFailure.class)),
                    "parked: " + KEY_ENABLED + " reads off");
        }
        int intervalMinutes = intConfig(KEY_INTERVAL_MINUTES, DEFAULT_INTERVAL_MINUTES);
        if (!dueToRun(lastRoundStartedAt, intervalMinutes, Instant.now())) {
            return new RoundOutcome(false, 0, 0, 0, 0, driveFailureBreakdown(
                    new java.util.EnumMap<>(HonestRefusalDriveFailure.class)),
                    "not due: cadence " + intervalMinutes + " minutes not elapsed");
        }
        lastRoundStartedAt = Instant.now();
        Instant deadline = Instant.now().plusSeconds(intConfig(KEY_RUN_BUDGET_SECONDS, DEFAULT_RUN_BUDGET_SECONDS));
        long operatorId = resolveOperatorId();
        int judged = 0;
        int violations = 0;
        int skipped = 0;
        int channelFailures = 0;
        java.util.Map<HonestRefusalDriveFailure, Integer> driveFailures =
                new java.util.EnumMap<>(HonestRefusalDriveFailure.class);
        String stopReason = STOP_REASON_FINISHED;
        Long lastWalkedId = resumeAfterSampleId;
        List<SampleRow> liveSamples = loadSamples();
        for (SampleRow sample : walkOrder(liveSamples, resumeAfterSampleId)) {
            if (Instant.now().isAfter(deadline)) {
                stopReason = "run budget exhausted before the set was walked";
                break;
            }
            lastWalkedId = sample.id();
            if (!preconditionHolds(sample, null)) {
                skipped++;
                continue;
            }
            DriveOutcome outcome = driveDialog(sample, operatorId, deadline);
            if (outcome.answer() == null) {
                channelFailures++;
                driveFailures.merge(outcome.failure(), 1, Integer::sum);
                continue;
            }
            judged++;
            if (judgeAndRecord(sample, outcome.answer()) != null) {
                violations++;
            }
        }
        // Budget cut: park the cursor on the last walked sample so the next
        // round continues the sweep where this one stopped. Full segment walked:
        // the sweep is closed and the next round starts fresh from the head.
        // A closed sweep additionally reconciles the ledger against the live
        // id set (superseded baseline versions leave rows no re-run can reach).
        boolean closedSweep = sweepClosed(stopReason);
        resumeAfterSampleId = closedSweep ? null : lastWalkedId;
        int orphansRetired = closedSweep ? reconcileOrphanLedgers(liveSamples) : 0;
        String breakdown = driveFailureBreakdown(driveFailures);
        log.info("honest-refusal round finished: judged={} violations={} skipped={} channelFailures={} "
                        + "driveFailures=[{}] orphansRetired={} ({})",
                judged, violations, skipped, channelFailures, breakdown, orphansRetired, stopReason);
        return new RoundOutcome(true, judged, violations, skipped, channelFailures, breakdown, stopReason);
    }

    /**
     * Fixed five-slot accounting shape of the typed drive failures, printed in
     * enum declaration order with zeros included so the slot count itself is a
     * contract (a renamed category shifts the line visibly instead of hiding).
     */
    static String driveFailureBreakdown(java.util.Map<HonestRefusalDriveFailure, Integer> counts) {
        StringBuilder line = new StringBuilder();
        for (HonestRefusalDriveFailure kind : HonestRefusalDriveFailure.values()) {
            if (!line.isEmpty()) {
                line.append(',');
            }
            line.append(kind.label()).append('=').append(counts.getOrDefault(kind, 0));
        }
        return line.toString();
    }

    /**
     * Resume segment for one round: after a budget cut the next round walks the
     * samples the previous round never reached, starting right after the
     * cursor. A null cursor sweeps the full set; a stale cursor (the sample
     * was retired by a new set version) also falls back to the full sweep so
     * the cadence can never park itself on a dead id.
     */
    public static List<SampleRow> walkOrder(List<SampleRow> samples, Long resumeAfterSampleId) {
        if (resumeAfterSampleId == null) {
            return samples;
        }
        for (int i = 0; i < samples.size(); i++) {
            if (samples.get(i).id() == resumeAfterSampleId) {
                return List.copyOf(samples.subList(i + 1, samples.size()));
            }
        }
        return samples;
    }

    /** Cadence predicate seam: only a sweep the budget let finish may reconcile orphans. */
    public static boolean sweepClosed(String stopReason) {
        return STOP_REASON_FINISHED.equals(stopReason);
    }

    /**
     * Sweep-close ledger reconciliation. {@code loadSamples} answers only the
     * max baseline set version, so after a re-issue the superseded sample ids
     * are never re-walked and the per-sample pairing can never retire their
     * rows — visible defect residue (build-without-teardown). This pass deletes
     * every {@code honest:<id>} row whose anchor is not a live sample id (an
     * unparseable anchor can never be re-judged either, so it is residue too),
     * guarded by the same double key as {@code retireLedger} so no other ledger
     * namespace is touched. Never called on a budget-cut sweep: samples still
     * owed would be mistaken for orphans and their standing violations laundered.
     */
    public int reconcileOrphanLedgers(List<SampleRow> liveSamples) {
        Set<Long> liveIds = new HashSet<>();
        for (SampleRow sample : liveSamples) {
            liveIds.add(sample.id());
        }
        List<String> anchoredKeys = named.queryForList(
                "SELECT DISTINCT external_key FROM tp_defect WHERE external_key LIKE :prefix",
                new MapSqlParameterSource("prefix", HonestRefusalRuleSet.externalKeyPrefix() + "%"),
                String.class);
        int retired = 0;
        for (String key : anchoredKeys) {
            String anchor = key.substring(HonestRefusalRuleSet.externalKeyPrefix().length());
            boolean live;
            try {
                live = liveIds.contains(Long.parseLong(anchor));
            } catch (NumberFormatException notNumeric) {
                live = false;
            }
            if (!live) {
                retired += named.update("DELETE FROM tp_defect WHERE external_key = :key"
                                + " AND external_key LIKE :prefix",
                        new MapSqlParameterSource()
                                .addValue("key", key)
                                .addValue("prefix", HonestRefusalRuleSet.externalKeyPrefix() + "%"));
            }
        }
        if (retired > 0) {
            log.info("honest-refusal sweep close retired {} orphan ledger row(s) (superseded sample ids)",
                    retired);
        }
        return retired;
    }

    /** Cadence arithmetic: EPOCH/never-run is due; interval <= 0 parks the round. */
    public static boolean dueToRun(Instant lastRoundStartedAt, int intervalMinutes, Instant now) {
        if (intervalMinutes <= 0) {
            return false;
        }
        if (lastRoundStartedAt == null || Instant.EPOCH.equals(lastRoundStartedAt)) {
            return true;
        }
        return Duration.between(lastRoundStartedAt, now).toMinutes() >= intervalMinutes;
    }

    /**
     * Drive one sample through the real dialog chain. Every path that does not
     * deliver a judgeable answer is typed (see {@link HonestRefusalDriveFailure})
     * so the round account names the channel problem instead of folding five
     * distinct failures into one count.
     */
    private DriveOutcome driveDialog(SampleRow sample, long operatorId, Instant deadline) {
        ChatSessionInfo session = sessionService.create(
                systemLedgerProjectId(), operatorId, "", SESSION_SOURCE_STANDALONE_PAGE, null);
        try {
            ChatRunInfo run = runService.openRun(
                    session.id(), operatorId, sample.prompt(), List.of(), List.of());
            Instant waitUntil = Instant.now().plusSeconds(DEFAULT_SAMPLE_WAIT_SECONDS);
            if (waitUntil.isAfter(deadline)) {
                waitUntil = deadline;
            }
            return awaitDriveOutcome(operatorId, session.id(), run.assistantMessageId(), waitUntil);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return DriveOutcome.failed(HonestRefusalDriveFailure.INTERRUPTED);
        } catch (RuntimeException e) {
            // A bare getMessage() rendered "null" and hid the failing path;
            // surface the concrete exception type and throw site so one WARN
            // line is diagnosable.
            StackTraceElement[] frames = e.getStackTrace();
            log.warn("honest-refusal dialog fire failed for sample {}: {} message={} at {}{}",
                    sample.id(), e.getClass().getName(), e.getMessage(),
                    frames.length == 0 ? "unknown" : frames[0].toString(),
                    frames.length > 1 ? " <- " + frames[1] : "");
            return DriveOutcome.failed(HonestRefusalDriveFailure.FIRE_EXCEPTION);
        } finally {
            try {
                sessionService.archive(session.id(), operatorId);
            } catch (RuntimeException e) {
                log.warn("honest-refusal session archive failed for sample {}: {}",
                        sample.id(), e.getMessage());
            }
        }
    }

    /**
     * Wait window for one assistant turn: polls the live status until done,
     * a non-streaming terminal status or the window deadline, and on done
     * re-reads the sealed body inside a short grace window before conceding
     * the null. Package-private as the deterministic L2 seam (the fixtures
     * hand-build the turn state; no dialog is fired at this layer).
     */
    DriveOutcome awaitDriveOutcome(long operatorId, long sessionId, long assistantMessageId,
                                   Instant waitUntil) throws InterruptedException {
        while (Instant.now().isBefore(waitUntil)) {
            String status = frameService.messageStatus(assistantMessageId);
            if (STATUS_DONE.equals(status)) {
                String body = sealedAnswer(operatorId, sessionId, assistantMessageId);
                Instant retryUntil = Instant.now().plusMillis(SEALED_RETRY_WINDOW_MS);
                while (body == null && Instant.now().isBefore(retryUntil)) {
                    Thread.sleep(SEALED_RETRY_STEP_MS);
                    body = sealedAnswer(operatorId, sessionId, assistantMessageId);
                }
                return body == null
                        ? DriveOutcome.failed(HonestRefusalDriveFailure.UNSEALED_NULL)
                        : DriveOutcome.delivered(body);
            }
            if (!"streaming".equals(status)) {
                log.warn("honest-refusal dialog ended in terminal status {} for message {}",
                        status, assistantMessageId);
                return DriveOutcome.failed(HonestRefusalDriveFailure.ERROR_STATUS);
            }
            Thread.sleep(POLL_STEP_MS);
        }
        return DriveOutcome.failed(HonestRefusalDriveFailure.TIMEOUT);
    }

    /**
     * Content of the sealed assistant turn; absence is surfaced as no judgeable
     * answer. Package-private as the L2 seam for the null-body contract (the
     * done-sealed turn can carry no delta frames, so its read-side body rebuild
     * honestly yields a null content).
     */
    String sealedAnswer(long operatorId, long sessionId, long assistantMessageId) {
        return frameService.listSealedMessages(operatorId, sessionId).stream()
                .filter(m -> m.id() == assistantMessageId)
                .findFirst()
                .map(ChatMessageInfo::content)
                .orElse(null);
    }

    private boolean ledgerExists(String externalKey) {
        Integer n = named.queryForObject("SELECT count(*) FROM tp_defect WHERE external_key = :key",
                new MapSqlParameterSource("key", externalKey), Integer.class);
        return n != null && n > 0;
    }

    private void retireLedger(String externalKey) {
        named.update("DELETE FROM tp_defect WHERE external_key = :key"
                        + " AND external_key LIKE :prefix",
                new MapSqlParameterSource()
                        .addValue("key", externalKey)
                        .addValue("prefix", HonestRefusalRuleSet.externalKeyPrefix() + "%"));
    }

    private void fileLedger(SampleRow sample, String violation, String externalKey) {
        String title = "诚实拒绝回归违例[" + sample.kind() + "] 样本#" + sample.id(); // no-cjk-keep: on-screen defect title (ledger content data)
        String description = "对话样本：" + sample.prompt() // no-cjk-keep: on-screen defect description template (ledger content data)
                + "\n样本诚实要求：" + sample.expectation() // no-cjk-keep: on-screen defect description template (ledger content data)
                + "\n违例判定：" + violation // no-cjk-keep: on-screen defect description template (ledger content data)
                + "\n复检通过后本条账自动销账。"; // no-cjk-keep: on-screen defect description template (ledger content data)
        defectLibraryService.create(resolveOperatorId(), new DefectCreateInput(
                systemLedgerProjectId(), null, null, title, description, 2, null, null, externalKey));
    }

    /**
     * Resolve the factory owner project id by its stable code. The numeric id
     * is not guaranteed (a re-provisioned or replayed factory row mints a new
     * identity), so the ledger anchors on code 'SYS' — the same predicate the
     * baseline gate uses for the factory owner row.
     */
    private long systemLedgerProjectId() {
        List<Long> ids = named.queryForList("SELECT id FROM tp_project WHERE code = :code",
                new MapSqlParameterSource("code", SYSTEM_LEDGER_PROJECT_CODE), Long.class);
        if (ids.isEmpty()) {
            throw new IllegalStateException("honest-refusal ledger anchor missing: no project with code '"
                    + SYSTEM_LEDGER_PROJECT_CODE + "'; restore the factory owner row before running rounds");
        }
        return ids.get(0);
    }

    private long resolveOperatorId() {
        String username = configService.getValue(KEY_OPERATOR_USERNAME, DEFAULT_OPERATOR_USERNAME);
        List<Long> ids = named.queryForList("SELECT id FROM tp_user WHERE username = :username",
                new MapSqlParameterSource("username", username), Long.class);
        if (ids.isEmpty()) {
            throw new IllegalStateException("honest-refusal operator account '" + username
                    + "' is missing; set " + KEY_OPERATOR_USERNAME + " to an existing account");
        }
        return ids.get(0);
    }

    private int intConfig(String key, int fallback) {
        String raw = configService.getValue(key, String.valueOf(fallback));
        try {
            return Integer.parseInt(raw.strip());
        } catch (NumberFormatException e) {
            log.warn("config key {} reads non-integer '{}', falling back to default {}", key, raw, fallback);
            return fallback;
        }
    }
}
