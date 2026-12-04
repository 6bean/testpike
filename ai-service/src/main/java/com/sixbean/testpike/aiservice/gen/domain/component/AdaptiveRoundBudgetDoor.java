package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Round-level budget door of the adaptive loop. The spending policy lives in
 * core ({@code CostBreakGuard}); this door only reads its verdict before each
 * round and, when the batch cap key is set, stops the batch once the batch's
 * own cost delta reaches that cap. The delta baseline is the month-to-date cost
 * seen on the batch's first round, so pre-existing project spend never counts
 * against a fresh batch.
 *
 * <p>A door that cannot be read is treated as unknown and does not stop the
 * batch: core still refuses the hard break when a generation task starts, so a
 * read hiccup must not turn into a false refusal here.
 */
public class AdaptiveRoundBudgetDoor {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveRoundBudgetDoor.class);

    /** Per-batch cost cap in cents; 0 = follow the project monthly budget only. */
    public static final String ROUND_BUDGET_CENTS_KEY = "ai.gen.adaptive.round-budget-cents";

    public static final int ROUND_BUDGET_FALLBACK = 0;

    public static final int ROUND_BUDGET_LOW = 0;

    public static final int ROUND_BUDGET_HIGH = 100_000_000;

    private final CoreGateway coreGateway;

    /** Month-to-date cost when this batch first asked; -1 = not captured yet. */
    private long batchBaselineCents = -1;

    public AdaptiveRoundBudgetDoor(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /**
     * @return true when the round may spend; false ends the batch with the
     *         budget terminal state
     */
    public boolean allowsRound(long projectId, int roundNo) {
        CoreGateway.CostGateBrief gate;
        try {
            gate = coreGateway.costGenerationGate(projectId);
        } catch (RuntimeException unreadable) {
            log.warn("adaptive round budget gate unreadable projectId={} round={} err={}; "
                    + "keeping the round, the core hard break still applies", projectId, roundNo,
                    unreadable.getMessage());
            return true;
        }
        if (gate == null) {
            log.warn("adaptive round budget gate empty projectId={} round={}; "
                    + "keeping the round, the core hard break still applies", projectId, roundNo);
            return true;
        }
        if (!gate.allowed()) {
            log.warn("adaptive round budget refused projectId={} round={} reason={}",
                    projectId, roundNo, gate.reason());
            return false;
        }
        int capCents = IntegerConfigReader.read(ROUND_BUDGET_CENTS_KEY, ROUND_BUDGET_FALLBACK,
                ROUND_BUDGET_LOW, ROUND_BUDGET_HIGH,
                () -> coreGateway.getSysConfig(ROUND_BUDGET_CENTS_KEY));
        if (capCents <= 0) {
            return true;
        }
        if (batchBaselineCents < 0) {
            batchBaselineCents = gate.costCents();
        }
        long batchSpentCents = gate.costCents() - batchBaselineCents;
        if (batchSpentCents >= capCents) {
            log.warn("adaptive round batch cap reached projectId={} round={} spentCents={} capCents={}",
                    projectId, roundNo, batchSpentCents, capCents);
            return false;
        }
        return true;
    }
}
