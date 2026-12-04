package com.sixbean.testpike.core.plans.domain.service.impl;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionCandidate;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionDecision;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionOutcome;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionScorer;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionWeights;
import com.sixbean.testpike.core.plans.domain.component.RiskTraceClosure;
import com.sixbean.testpike.core.plans.domain.component.TraceObjectRef;
import com.sixbean.testpike.core.plans.domain.service.RiskSelectionService;
import java.time.LocalTime;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Wiring seam between the hot-updatable selection configuration and the pure
 * kernels built in the previous slices: the traceability closure resolves the
 * change diff into candidates, the scorer splits them into the execution
 * subset and the disclosed skip tail.
 *
 * Mode semantics:
 * <ul>
 *   <li>{@code full} — every candidate runs (default, keeps existing installs
 *       byte-for-byte on the old all-cases behaviour);</li>
 *   <li>{@code risk-subset} — the scorer keeps the budget percentage;</li>
 *   <li>{@code night-full} — risk subset by day, full sweep inside the night
 *       window, so a nightly regression still covers everything.</li>
 * </ul>
 * Any missing, unparsable or out-of-range value falls back to its documented
 * default instead of shrinking a run: a configuration typo must never hide a
 * case, and a zero-sum weight set is replaced by the default weights because
 * the kernel would (rightly) refuse to order a weightless batch.
 */
@Service
public class RiskSelectionServiceImpl implements RiskSelectionService {

    static final String MODE_FULL = "full";
    static final String MODE_RISK_SUBSET = "risk-subset";
    static final String MODE_NIGHT_FULL = "night-full";

    private static final int DEFAULT_SUBSET_PERCENT = 30;
    private static final int DEFAULT_HOP_WEIGHT = 40;
    private static final int DEFAULT_FAILURE_WEIGHT = 40;
    private static final int DEFAULT_DEFECT_WEIGHT = 20;
    private static final int DEFAULT_HOP_DECAY_STEP = 15;
    private static final int DEFAULT_DEFECT_CAP = 3;
    private static final int DEFAULT_HOP_BUDGET = 3;
    private static final int DEFAULT_STATS_WINDOW_DAYS = 30;
    private static final LocalTime DEFAULT_NIGHT_START = LocalTime.of(22, 0);
    private static final LocalTime DEFAULT_NIGHT_END = LocalTime.of(6, 0);

    private final ConfigService config;
    private final RiskSelectionScorer scorer;
    private final RiskTraceClosure closure;

    public RiskSelectionServiceImpl(ConfigService config, RiskSelectionScorer scorer,
            RiskTraceClosure closure) {
        this.config = config;
        this.scorer = scorer;
        this.closure = closure;
    }

    @Override
    public RiskSelectionDecision decide(List<RiskSelectionCandidate> candidates, LocalTime now) {
        String mode = config.getValue("exec.selection.mode", MODE_FULL).trim().toLowerCase();
        boolean nightActive = MODE_NIGHT_FULL.equals(mode) && insideNightWindow(now);
        boolean fullSweep = !MODE_RISK_SUBSET.equals(mode) && (!MODE_NIGHT_FULL.equals(mode) || nightActive);
        int percent = readInt("exec.selection.subset-percent", DEFAULT_SUBSET_PERCENT, 1, 100);

        int hopWeight = readInt("exec.selection.hop-weight", DEFAULT_HOP_WEIGHT, 0, 100);
        int failureWeight = readInt("exec.selection.failure-weight", DEFAULT_FAILURE_WEIGHT, 0, 100);
        int defectWeight = readInt("exec.selection.defect-weight", DEFAULT_DEFECT_WEIGHT, 0, 100);
        if (hopWeight + failureWeight + defectWeight <= 0) {
            hopWeight = DEFAULT_HOP_WEIGHT;
            failureWeight = DEFAULT_FAILURE_WEIGHT;
            defectWeight = DEFAULT_DEFECT_WEIGHT;
        }
        int hopDecayStep = readInt("exec.selection.hop-decay-step", DEFAULT_HOP_DECAY_STEP, 0, 50);
        int defectCap = readInt("exec.selection.defect-cap", DEFAULT_DEFECT_CAP, 1, 20);

        RiskSelectionWeights weights = new RiskSelectionWeights(hopWeight, failureWeight, defectWeight,
                hopDecayStep, defectCap, fullSweep ? 100 : percent);
        RiskSelectionOutcome outcome = scorer.select(candidates, weights);
        return new RiskSelectionDecision(mode, fullSweep, nightActive, percent, outcome);
    }

    @Override
    public RiskSelectionDecision decideForChange(List<TraceObjectRef> changedObjects, LocalTime now) {
        int maxHops = readInt("exec.trace.max-hops", DEFAULT_HOP_BUDGET, 1, 6);
        int statsWindowDays = readInt("exec.stats.window-days", DEFAULT_STATS_WINDOW_DAYS, 1, 365);
        List<RiskSelectionCandidate> candidates = closure.resolve(changedObjects, maxHops, statsWindowDays);
        return decide(candidates, now);
    }

    /** Night window is {@code HH:mm-HH:mm} and may cross midnight; dirty values keep the default. */
    private boolean insideNightWindow(LocalTime now) {
        LocalTime start = DEFAULT_NIGHT_START;
        LocalTime end = DEFAULT_NIGHT_END;
        String raw = config.getValue("exec.selection.night-window", "");
        if (raw != null && raw.contains("-")) {
            String[] parts = raw.trim().split("-", 2);
            try {
                LocalTime parsedStart = LocalTime.parse(parts[0].trim());
                LocalTime parsedEnd = LocalTime.parse(parts[1].trim());
                start = parsedStart;
                end = parsedEnd;
            } catch (Exception e) {
                // keep the documented default window on unparsable input
            }
        }
        if (start.equals(end)) {
            return false;
        }
        if (start.isBefore(end)) {
            return !now.isBefore(start) && now.isBefore(end);
        }
        return !now.isBefore(start) || now.isBefore(end);
    }

    /** Missing/unparsable/out-of-range values fall back to the seeded default, never to zero. */
    private int readInt(String key, int defaultValue, int min, int max) {
        String raw = config.getValue(key, String.valueOf(defaultValue));
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed < min || parsed > max ? defaultValue : parsed;
        } catch (Exception e) {
            return defaultValue;
        }
    }
}
