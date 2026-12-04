package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.judge.api.dto.RubricFamilyView;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RuleVerdict;
import com.sixbean.testpike.core.judge.domain.service.JudgeRubricService;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Judge pre-review at case intake for AI-generated cases.
 *
 * <p>When a generated case is created, the platform already holds everything
 * needed for a cheap divergence check: a published rubric family, the
 * deterministic rule engine and the pre-review gate. This component runs
 * those three over the case text (title plus aggregated steps) and returns
 * the route to persist. It never calls a model, never approves, never
 * rejects — the human confirmation door and the review chain stay exactly
 * where they are.</p>
 *
 * <p>Fail-open by design: a disabled intake key returns an empty verdict so
 * the create path does not touch the columns at all; a missing published
 * rubric or any runtime failure folds to the not-reviewed route instead of
 * breaking case creation. Rubric lookup goes through the rubric service only
 * (no second SQL in this component).</p>
 */
@Component
public class CaseIntakePreReview {

    /** tp_judge_rubric status 2 = full release; 1 is gray, 3 is history. */
    private static final int STATUS_FULL_RELEASE = 2;

    private final JudgeRubricService rubricService;
    private final JudgeRuleEngine ruleEngine;
    private final JudgePreReviewGate gate;
    private final JudgePreReviewConfig config;

    public CaseIntakePreReview(JudgeRubricService rubricService, JudgeRuleEngine ruleEngine,
                               JudgePreReviewGate gate, JudgePreReviewConfig config) {
        this.rubricService = rubricService;
        this.ruleEngine = ruleEngine;
        this.gate = gate;
        this.config = config;
    }

    public Optional<CaseIntakeVerdict> review(String caseText) {
        JudgeIntakeParams intake = config.loadIntake();
        if (!intake.enabled()) {
            return Optional.empty();
        }
        try {
            RubricFamilyView family = rubricService.listLatest().stream()
                    .filter(f -> f.id() != null
                            && intake.rubricDomain().equals(f.domain())
                            && Integer.valueOf(STATUS_FULL_RELEASE).equals(f.status()))
                    .max(Comparator.comparingInt(f -> f.version() == null ? 0 : f.version()))
                    .orElse(null);
            if (family == null) {
                return Optional.of(new CaseIntakeVerdict(CaseIntakeVerdict.ROUTE_NOT_REVIEWED,
                        List.of(CaseIntakeVerdict.REASON_NO_PUBLISHED_RUBRIC)));
            }
            RubricView rubric = rubricService.detail(family.id());
            RuleVerdict rule = ruleEngine.run(
                    rubric == null ? List.of() : rubric.rules(), caseText, null);
            Integer ruleScore = rule == null ? null : rule.ruleScore();
            if (ruleScore == null) {
                return Optional.of(new CaseIntakeVerdict(CaseIntakeVerdict.ROUTE_NOT_REVIEWED,
                        List.of(CaseIntakeVerdict.REASON_NO_RULE_SCORE)));
            }
            JudgePreReviewOutcome outcome = gate.assess(ruleScore, Map.of(), ruleScore, config.load());
            int route = outcome.route() == JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW
                    ? CaseIntakeVerdict.ROUTE_PRIORITY
                    : CaseIntakeVerdict.ROUTE_NORMAL;
            return Optional.of(new CaseIntakeVerdict(route, outcome.divergenceReasons()));
        } catch (RuntimeException e) {
            return Optional.of(new CaseIntakeVerdict(CaseIntakeVerdict.ROUTE_NOT_REVIEWED,
                    List.of(CaseIntakeVerdict.REASON_INTAKE_ERROR)));
        }
    }
}
