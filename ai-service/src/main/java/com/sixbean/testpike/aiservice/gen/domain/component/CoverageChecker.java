package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigDoubles;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * <p> delivers that semantic upgrade: with the
 * {@link SemanticMatcher} wired, each criterion is reconciled against the
 * case aggregate text by embedding cosine (hot key
 * {@code ai.gen.coverage-semantic-threshold}, read fresh per check).
 * The fragment rule stays the degraded shape: when the embedding chain fails
 * the WHOLE check falls back to it with one WARN naming the task (zero
 * drift, generation never blocks on the reconcile), and a
 * null collaborator reproduces the M1 verdict exactly.
 *
 */
public class CoverageChecker {

    private static final Logger log = LoggerFactory.getLogger(CoverageChecker.class);

    
    private static final int KEYWORD_LEN = 6;

    /** K8 hot key: cosine verdict line, seeded 0.82, accepted 0.5..0.99.
     *  Public: the rule ledger reconciles with this SAME floor (one line,
     *  no second threshold, R40). */
    public static final String SEMANTIC_THRESHOLD_KEY = "ai.gen.coverage-semantic-threshold";

    public static final double DEFAULT_THRESHOLD = 0.82;

    public static final double THRESHOLD_MIN = 0.5;

    public static final double THRESHOLD_MAX = 0.99;

    /** null = no config reads available → the checker stays on the legacy shape. */
    private final CoreGateway coreGateway;

    /** null = not wired → legacy fragment verdict (3a constructor convention). */
    private final SemanticMatcher semanticMatcher;

    /** Legacy shape without collaborators (test wiring only — Spring always
     *  takes the wired bean constructor below). */
    public CoverageChecker() {
        this(null, null);
    }

    /** Optional process-event sink: the degradation lands on the task tail so
     *  the operator sees "semantic check unavailable, fragment match used" in
     *  the same stream as every other milestone. */
    private final com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore processEvents;

    public CoverageChecker(CoreGateway coreGateway, SemanticMatcher semanticMatcher) {
        this(coreGateway, semanticMatcher, null);
    }

    public CoverageChecker(CoreGateway coreGateway, SemanticMatcher semanticMatcher,
                           com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore processEvents) {
        this.coreGateway = coreGateway;
        this.semanticMatcher = semanticMatcher;
        this.processEvents = processEvents;
    }

    /**
     * @param projectId embedding routing anchor (cost/model selection); unused
     *                  on the legacy path
     * @param taskId    only names the degrade WARN — generation logs stay traceable
     */
    public CoverageResult check(String acceptanceCriteria, String caseText,
                                long projectId, long taskId) {
        List<String> criteria = split(acceptanceCriteria);
        if (criteria.isEmpty()) {
            return new CoverageResult(true, true, 0, List.of());
        }
        if (semanticMatcher != null && coreGateway != null) {
            double threshold = SysConfigDoubles.parse(
                    coreGateway.getSysConfig(SEMANTIC_THRESHOLD_KEY),
                    DEFAULT_THRESHOLD, THRESHOLD_MIN, THRESHOLD_MAX);
            try {
                return semanticVerdict(criteria, caseText, projectId, threshold);
            } catch (ServiceException unavailable) {
                // fail-open degrade: the verdict itself never disappears, only
                // this round's reconciliation precision is lost (zero drift)
                log.warn("semantic coverage reconciliation unavailable, falling back to the "
                        + "fragment-match verdict taskId={} projectId={} cause={}",
                        taskId, projectId, unavailable.getMessage());
                recordDegrade(taskId, unavailable.getMessage());
            }
        }
        return fragmentVerdict(criteria, caseText);
    }

    /** Semantic verdict: cosine of each criterion against the aggregate text
     *  at or above the line = covered; one batched round-trip answers all. */
    private CoverageResult semanticVerdict(List<String> criteria, String caseText,
                                           long projectId, double threshold) {
        List<Double> similarities = semanticMatcher.similarities(criteria, caseText, projectId);
        int covered = 0;
        List<String> uncovered = new ArrayList<>();
        for (int i = 0; i < criteria.size(); i++) {
            if (similarities.get(i) >= threshold) {
                covered++;
            } else {
                uncovered.add(criteria.get(i));
            }
        }
        return new CoverageResult(uncovered.isEmpty(), false, covered, uncovered);
    }

    /** M1 fragment verdict (the degraded and switched-off shape, semantics unchanged). */
    private CoverageResult fragmentVerdict(List<String> criteria, String caseText) {
        String normalizedText = normalize(caseText);
        int covered = 0;
        List<String> uncovered = new ArrayList<>();
        for (String item : criteria) {
            if (matches(item, normalizedText)) {
                covered++;
            } else {
                uncovered.add(item);
            }
        }
        return new CoverageResult(uncovered.isEmpty(), false, covered, uncovered);
    }

    
    private boolean matches(String item, String normalizedText) {
        String compact = normalize(item);
        if (compact.isEmpty()) {
            return true;
        }
        List<String> fragments = new ArrayList<>();
        String head = compact.substring(0, Math.min(KEYWORD_LEN, compact.length()));
        fragments.add(head);
        if (compact.length() > KEYWORD_LEN) {
            String tail = compact.substring(compact.length() - KEYWORD_LEN);
            if (!tail.equals(head)) {
                fragments.add(tail);
            }
        }
        for (String frag : fragments) {
            if (normalizedText.contains(frag)) {
                return true;
            }
        }
        return false;
    }

    
    private List<String> split(String criteria) {
        List<String> result = new ArrayList<>();
        if (criteria == null || criteria.isBlank()) {
            return result;
        }
        for (String line : criteria.split("[\\n;；]")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    
    private String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "");
    }

    /**
     * Three-element degradation notice on the task ledger: what happened (the
     * embedding-backed semantic check is unavailable), why (the provider error
     * verbatim), and where the operator fixes it. A silent fragment-match
     * verdict looks identical to a semantic one, so the run must say which it
     * got.
     */
    private void recordDegrade(long taskId, String cause) {
        if (processEvents == null) {
            return;
        }
        try {
            processEvents.record("steps-gen", String.valueOf(taskId), String.valueOf(taskId), "warn",
                    "语义覆盖核对不可用，本轮按片段匹配判定（结论精度下降）；原因：向量模型调用失败（"  // no-cjk-keep: operator-facing degrade notice (R63 three-element)
                            + cause + "）。修法：到「系统设置 > 模型管理」核对向量模型端点与标识，"  // no-cjk-keep: operator-facing degrade notice (R63 three-element)
                            + "或在项目设置指定本项目的向量模型后重试", // no-cjk-keep: operator-facing refusal (R63 three-element)
                    "{\"code\":\"embedding-coverage-degrade\"}");
        } catch (RuntimeException ignored) {
            // never let the notice break the verdict path
        }
    }
}
