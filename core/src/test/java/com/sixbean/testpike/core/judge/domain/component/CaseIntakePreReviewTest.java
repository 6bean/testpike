package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.judge.api.dto.RubricFamilyView;
import com.sixbean.testpike.core.judge.api.dto.RubricView;
import com.sixbean.testpike.core.judge.api.dto.RuleVerdict;
import com.sixbean.testpike.core.judge.domain.service.JudgeRubricService;
import com.sixbean.testpike.core.executor.domain.component.InMemoryConfigServiceStub;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * L2 contract for the intake pre-review component.
 *
 * <p>The component answers one question at enqueue time — does the platform
 * already hold enough judge signal to say the case is unremarkable? It reads
 * the latest published rubric family through the rubric service (no second
 * SQL), runs the deterministic rule engine over the generated text and hands
 * the scores to the divergence gate. Every failure shape folds to route 0
 * (not pre-reviewed) instead of breaking the create chain, and a disabled
 * intake key means the columns are never touched at all.</p>
 */
class CaseIntakePreReviewTest {

    private final JudgeRubricService rubricService = mock(JudgeRubricService.class);
    private final JudgeRuleEngine ruleEngine = mock(JudgeRuleEngine.class);

    private CaseIntakePreReview intakeWith(Map<String, String> configValues) {
        return new CaseIntakePreReview(rubricService, ruleEngine,
                new JudgePreReviewGate(), new JudgePreReviewConfig(new InMemoryConfigServiceStub(configValues)));
    }

    private static RubricFamilyView family(long id, String domain, int status) {
        return new RubricFamilyView(id, "case-rubric", domain, 3, 60, status, "2026-11-28 00:00:00");
    }

    private void stubPublishedRubric(long id) {
        when(rubricService.listLatest()).thenReturn(List.of(family(id, "case", 2)));
        when(rubricService.detail(id)).thenReturn(new RubricView(id, "case-rubric", "case", 3,
                List.of(), List.of(), "direct", 60, null, null, 2, null, null));
    }

    @Test
    void disabledIntakeLeavesTheVerdictAbsentSoColumnsKeepDefaults() {
        CaseIntakePreReview intake = intakeWith(Map.of("judge.prereview.intake.enabled", "0"));
        assertTrue(intake.review("any case text").isEmpty());
    }

    @Test
    void missingPublishedRubricFoldsToRouteZero() {
        when(rubricService.listLatest()).thenReturn(List.of());
        CaseIntakePreReview intake = intakeWith(Map.of());
        Optional<CaseIntakeVerdict> verdict = intake.review("登录成功后首页展示欢迎语");
        assertTrue(verdict.isPresent());
        assertEquals(CaseIntakeVerdict.ROUTE_NOT_REVIEWED, verdict.get().route());
        assertEquals(List.of(CaseIntakeVerdict.REASON_NO_PUBLISHED_RUBRIC), verdict.get().reasons());
    }

    @Test
    void grayOnlyFamilyIsNotPublishedAndFoldsToRouteZero() {
        when(rubricService.listLatest()).thenReturn(List.of(family(9L, "case", 1)));
        CaseIntakePreReview intake = intakeWith(Map.of());
        Optional<CaseIntakeVerdict> verdict = intake.review("any case text");
        assertTrue(verdict.isPresent());
        assertEquals(CaseIntakeVerdict.ROUTE_NOT_REVIEWED, verdict.get().route());
        assertEquals(List.of(CaseIntakeVerdict.REASON_NO_PUBLISHED_RUBRIC), verdict.get().reasons());
    }

    @Test
    void healthyRuleScoreRoutesNormalQueue() {
        stubPublishedRubric(9L);
        when(ruleEngine.run(any(), any(), any())).thenReturn(new RuleVerdict(90, List.of(), false));
        CaseIntakePreReview intake = intakeWith(Map.of());
        Optional<CaseIntakeVerdict> verdict = intake.review("登录成功后首页展示欢迎语");
        assertTrue(verdict.isPresent());
        assertEquals(CaseIntakeVerdict.ROUTE_NORMAL, verdict.get().route());
        assertTrue(verdict.get().reasons().isEmpty());
    }

    @Test
    void borderlineScoreRoutesPriorityReview() {
        stubPublishedRubric(9L);
        when(ruleEngine.run(any(), any(), any())).thenReturn(new RuleVerdict(62, List.of(), false));
        CaseIntakePreReview intake = intakeWith(Map.of());
        Optional<CaseIntakeVerdict> verdict = intake.review("登录成功后首页展示欢迎语");
        assertTrue(verdict.isPresent());
        assertEquals(CaseIntakeVerdict.ROUTE_PRIORITY, verdict.get().route());
        assertEquals(List.of(JudgePreReviewGate.REASON_BORDERLINE_SCORE), verdict.get().reasons());
    }

    @Test
    void engineFailureFailsOpenToRouteZeroWithoutBreakingTheChain() {
        stubPublishedRubric(9L);
        when(ruleEngine.run(any(), any(), any())).thenThrow(new IllegalStateException("checker down"));
        CaseIntakePreReview intake = intakeWith(Map.of());
        Optional<CaseIntakeVerdict> verdict = intake.review("登录成功后首页展示欢迎语");
        assertTrue(verdict.isPresent());
        assertEquals(CaseIntakeVerdict.ROUTE_NOT_REVIEWED, verdict.get().route());
        assertEquals(List.of(CaseIntakeVerdict.REASON_INTAKE_ERROR), verdict.get().reasons());
    }
}
