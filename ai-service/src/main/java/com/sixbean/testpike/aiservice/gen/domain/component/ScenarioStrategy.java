package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioItem;
import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioKind;

import java.util.ArrayList;
import java.util.List;

/**
 * Priority strategy of the stage0 scenario enumeration (, ruling
 * section 3 item 3): P0 requirements are the ones the product depends on, so
 * their list must keep the counter examples and boundaries the proposer is
 * asked to expand; P2 requirements only need the main flow (with equivalent
 * positives), trimming the scenario noise that would multiply their case
 * count; P1 keeps everything the proposer produced. Mandatory-kind gaps are
 * reported as disputes for the shared deliberation ring's checker segment —
 * this class only states which kinds are mandatory, it never runs a second
 * loop .
 * <p>The per-requirement cap and the master switch are hot K8 rows
 * ({@code ai.gen.scenario-expand.enabled} / {@code
 * ai.gen.scenario-max-per-requirement}); an unreadable row degrades to the
 * factory default instead of taking the generation run down. Switch OFF
 * restores the legacy one-line-one-case behaviour entirely — the caller
 * checks it before ever reaching these methods.
 */
public final class ScenarioStrategy {

    /** K8 master switch (shipped on; off = legacy one-case-per-line). */
    public static final String KEY_EXPAND_ENABLED = "ai.gen.scenario-expand.enabled";

    /** K8 per-requirement scenario cap, factory 8, adjudicated range 1..20. */
    public static final String KEY_MAX_PER_REQUIREMENT = "ai.gen.scenario-max-per-requirement";

    public static final int FACTORY_MAX_SCENARIOS = 8;

    private static final int MIN_SCENARIOS = 1;
    private static final int MAX_SCENARIOS = 20;

    /** priority ints follow the GeneratedCase convention: 0=P0 1=P1 2=P2. */
    private static final int PRIORITY_P0 = 0;
    private static final int PRIORITY_P2 = 2;

    private ScenarioStrategy() {
    }

    /**
     * Scenarios that survive the priority filter, original order kept: P2
     * drops counter examples, boundaries and state combinations, everything
     * else keeps the whole list.
     */
    public static List<ScenarioItem> retainedForPriority(List<ScenarioItem> items, int priority) {
        if (priority != PRIORITY_P2) {
            return List.copyOf(items);
        }
        List<ScenarioItem> kept = new ArrayList<>();
        for (ScenarioItem item : items) {
            if (item.kind() == ScenarioKind.MAIN_FLOW || item.kind() == ScenarioKind.EQUIVALENCE) {
                kept.add(item);
            }
        }
        return kept;
    }

    /**
     * Kinds a requirement at this priority must cover (the single rule source:
     * the checker below derives its gaps from it, and the proposer brief below
     * spells the same list out so the first pass is complete — a revision only
     * happens when a mandated kind is genuinely missing). P0 mandates counter
     * example + boundary, P2 mandates the main flow, P1 mandates nothing
     * beyond the list itself.
     */
    public static List<ScenarioKind> mandatoryKinds(int priority) {
        if (priority == PRIORITY_P0) {
            return List.of(ScenarioKind.COUNTER_EXAMPLE, ScenarioKind.BOUNDARY);
        }
        if (priority == PRIORITY_P2) {
            return List.of(ScenarioKind.MAIN_FLOW);
        }
        return List.of();
    }

    /**
     * Mandatory kinds still absent after the filter — the checker segment of
     * the deliberation ring feeds these back as named disputes (empty list =
     * converged).
     */
    public static List<ScenarioKind> missingMandatoryKinds(int priority, List<ScenarioItem> items) {
        List<ScenarioKind> missing = new ArrayList<>();
        for (ScenarioKind kind : mandatoryKinds(priority)) {
            if (items.stream().noneMatch(i -> i.kind() == kind)) {
                missing.add(kind);
            }
        }
        return missing;
    }

    /** Mandatory-kind clause rendered from {@link #mandatoryKinds(int)}; empty for priorities without one. */
    static String mandatoryKindClause(int priority) {
        List<ScenarioKind> mandated = mandatoryKinds(priority);
        if (mandated.isEmpty()) {
            return "";
        }
        String codes = String.join("、", mandated.stream().map(ScenarioKind::code).toList()); // no-cjk-keep: zh list separator inside the prompt clause
        return "必须覆盖 " + codes + "（缺少任一型会被退回补齐）"; // no-cjk-keep: zh prompt clause the model reads
    }

    /**
     * Cap from the raw config value: blank/unreadable falls back to 8,
     * anything else clamps into 1..20 whatever the row says.
     */
    public static int scenarioCap(String rawMaxConfigValue) {
        if (rawMaxConfigValue == null || rawMaxConfigValue.isBlank()) {
            return FACTORY_MAX_SCENARIOS;
        }
        try {
            int parsed = Integer.parseInt(rawMaxConfigValue.trim());
            return Math.min(Math.max(parsed, MIN_SCENARIOS), MAX_SCENARIOS);
        } catch (NumberFormatException unreadable) {
            return FACTORY_MAX_SCENARIOS;
        }
    }

    /** Trims the list to the cap (selection preview never shows more). */
    public static List<ScenarioItem> cap(List<ScenarioItem> items, int maxScenarios) {
        return items.size() <= maxScenarios ? items : List.copyOf(items.subList(0, maxScenarios));
    }

    /**
     * One-line prompt brief for the proposer segment: which kinds the draft
     * must expand for this priority (P0 rich, P2 main flow only, P1 standard).
     * Text only — no model call, no second loop. The must-cover part is
     * rendered from {@link #mandatoryKinds(int)} — the same rule the checker
     * uses — so the first pass already carries every mandated kind and a
     * revision only fires when one is truly missing; optional kinds stay
     * advisory (P0 keeps state-combination conditional).
     */
    public static String proposerKindBrief(int priority) {
        if (priority == PRIORITY_P2) {
            String onlyPositive = "只列主流程与等价正例（main-flow、equivalence），不要反例、边界与状态组合；"; // no-cjk-keep: zh prompt clause the model reads
            return onlyPositive + mandatoryKindClause(priority);
        }
        if (priority == PRIORITY_P0) {
            String mustCoverFirst = "先列主流程与等价正例（main-flow、equivalence），"; // no-cjk-keep: zh prompt clause the model reads
            return mustCoverFirst + mandatoryKindClause(priority)
                    + "，条件允许时补 state-combination"; // no-cjk-keep: zh prompt clause the model reads
        }
        return "覆盖 main-flow 与 equivalence，并按需求点特征补充 counter-example、boundary、state-combination";
    }
}
