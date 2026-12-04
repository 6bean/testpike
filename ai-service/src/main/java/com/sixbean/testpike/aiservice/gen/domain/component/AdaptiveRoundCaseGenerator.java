package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.judge.domain.component.AdaptiveRoundEvidencePublisher;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;

import java.util.ArrayList;
import java.util.List;

/**
 * Adaptive multi-round case generator: the supervisor proposes a turn, the
 * target answers it through the shared dispatch surface, the answer's coverage
 * is measured with the single {@link CoverageChecker}, and the next proposal is
 * driven by what the target actually answered. Terminal states are explicit
 * (round cap, all criteria covered, a flat round, budget refusal), so a batch
 * never ends silently.
 *
 * <p>Invariants kept here:
 * <ul>
 *   <li>cost before call — the budget door is consulted before every round;</li>
 *   <li>rounds are capped by {@code ai.gen.adaptive.max-rounds} (factory 3,
 *       range 1..6, hot reload);</li>
 *   <li>early stop on a round that adds no coverage when
 *       {@code ai.gen.adaptive.stop-on-flat} is on;</li>
 *   <li>no judgement is re-derived: coverage, failure class and budget all
 *       come from their existing single sources through {@link AdaptiveRoundPorts}.</li>
 * </ul>
 *
 * Produces conversation-case evidence only; writing draft cases into the
 * formal tables stays behind the existing confirm gate.
 */
public class AdaptiveRoundCaseGenerator {

    /** Round cap key; factory 3, accepted 1..6, read fresh per batch. */
    public static final String MAX_ROUNDS_KEY = "ai.gen.adaptive.max-rounds";

    /** Flat-round stop key; factory on. */
    public static final String STOP_ON_FLAT_KEY = "ai.gen.adaptive.stop-on-flat";

    public static final int MAX_ROUNDS_FALLBACK = 3;

    public static final int MAX_ROUNDS_LOW = 1;

    public static final int MAX_ROUNDS_HIGH = 6;

    /** null = no config reads available; the factory shape applies. */
    private final CoreGateway coreGateway;

    private final CoverageChecker coverageChecker;

    private final AdaptiveRoundPorts ports;

    /** Optional process trail; null keeps the legacy wiring a silent no-op. */
    private final AdaptiveRoundTrail trail;

    /** Optional evidence door; null keeps batches in memory only (tests). */
    private final AdaptiveRoundEvidencePublisher publisher;

    /**
     * @param coreGateway     config source for the two hot keys (nullable)
     * @param coverageChecker the single coverage judgement source (required)
     * @param ports           supervisor / dispatch / budget doors (required)
     */
    public AdaptiveRoundCaseGenerator(CoreGateway coreGateway, CoverageChecker coverageChecker,
                                      AdaptiveRoundPorts ports) {
        this(coreGateway, coverageChecker, ports, null);
    }

    /**
     * @param trail process trail through the shared event door (nullable)
     */
    public AdaptiveRoundCaseGenerator(CoreGateway coreGateway, CoverageChecker coverageChecker,
                                      AdaptiveRoundPorts ports, AdaptiveRoundTrail trail) {
        this(coreGateway, coverageChecker, ports, trail, null);
    }

    /**
     * @param trail     process trail through the shared event door (nullable)
     * @param publisher eval-set evidence door for the finished batch (nullable;
     *                  when present the batch's turn sequence is landed as one
     *                  conversation sample, nothing else is written)
     */
    public AdaptiveRoundCaseGenerator(CoreGateway coreGateway, CoverageChecker coverageChecker,
                                      AdaptiveRoundPorts ports, AdaptiveRoundTrail trail,
                                      AdaptiveRoundEvidencePublisher publisher) {
        this.coreGateway = coreGateway;
        this.coverageChecker = coverageChecker;
        this.ports = ports;
        this.trail = trail;
        this.publisher = publisher;
    }

    /**
     * Run one adaptive batch.
     *
     * @param projectId          project anchor for config, budget and routing
     * @param taskId             names degrade warnings and anchors the evidence
     * @param seedScenario       starting scenario the supervisor expands
     * @param acceptanceCriteria newline- or semicolon-separated criteria; the
     *                           coverage source decides how they are matched
     */
    public AdaptiveRoundOutcome generate(long projectId, long taskId, String seedScenario,
                                         String acceptanceCriteria) {
        return generate(projectId, taskId, AdaptiveRoundPorts.TARGET_API, seedScenario,
                acceptanceCriteria);
    }

    /**
     * Run one adaptive batch against the named target channel. Only the API
     * channel is dispatchable today; the page channel is refused by the
     * supervisor door before any call, never faked.
     */
    public AdaptiveRoundOutcome generate(long projectId, long taskId, String targetType,
                                         String seedScenario, String acceptanceCriteria) {
        int maxRounds = maxRounds();
        boolean stopOnFlat = stopOnFlat();
        List<AdaptiveRoundEvent> events = new ArrayList<>();
        int bestCovered = -1;
        int flatRounds = 0;
        AdaptiveRoundStopReason reason = AdaptiveRoundStopReason.MAX_ROUNDS;
        if (trail != null) {
            trail.batchOpened(taskId, targetType, maxRounds);
        }
        for (int roundNo = 1; roundNo <= maxRounds; roundNo++) {
            if (!ports.allowsRound(projectId, roundNo)) {
                reason = AdaptiveRoundStopReason.BUDGET_EXHAUSTED;
                break;
            }
            String proposal = ports.propose(projectId, roundNo, targetType, seedScenario,
                    acceptanceCriteria, List.copyOf(events));
            AdaptiveRoundAnswer answer = ports.probe(projectId, proposal);
            CoverageResult coverage = coverageChecker.check(
                    acceptanceCriteria, answer.answerText(), projectId, taskId);
            flatRounds = coverage.coveredCount() <= bestCovered ? flatRounds + 1 : 0;
            bestCovered = Math.max(bestCovered, coverage.coveredCount());
            events.add(new AdaptiveRoundEvent(roundNo, proposal, answer.answerText(),
                    answer.classification(), coverage.coveredCount(), coverage.uncovered()));
            if (trail != null) {
                trail.roundLanded(taskId, events.get(events.size() - 1));
            }
            if (coverage.passed()) {
                reason = AdaptiveRoundStopReason.ALL_COVERED;
                break;
            }
            if (stopOnFlat && flatRounds > 0) {
                reason = AdaptiveRoundStopReason.FLAT;
                break;
            }
        }
        AdaptiveRoundOutcome outcome = new AdaptiveRoundOutcome(reason, flatRounds,
                List.copyOf(events));
        if (trail != null) {
            trail.batchClosed(taskId, outcome);
        }
        if (publisher != null) {
            publisher.publish(taskId, outcome, expectationOf(seedScenario, acceptanceCriteria));
        }
        return outcome;
    }

    /** Sample expectation: the acceptance criteria when given, else the seed. */
    private static String expectationOf(String seedScenario, String acceptanceCriteria) {
        return acceptanceCriteria != null && !acceptanceCriteria.isBlank()
                ? acceptanceCriteria : seedScenario;
    }

    private int maxRounds() {
        return IntegerConfigReader.read(MAX_ROUNDS_KEY, MAX_ROUNDS_FALLBACK,
                MAX_ROUNDS_LOW, MAX_ROUNDS_HIGH,
                () -> coreGateway == null ? null : coreGateway.getSysConfig(MAX_ROUNDS_KEY));
    }

    private boolean stopOnFlat() {
        String raw = coreGateway == null ? null : coreGateway.getSysConfig(STOP_ON_FLAT_KEY);
        return SysConfigBooleans.parse(raw, true);
    }
}
