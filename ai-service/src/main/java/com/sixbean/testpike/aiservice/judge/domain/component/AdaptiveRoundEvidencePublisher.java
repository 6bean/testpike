package com.sixbean.testpike.aiservice.judge.domain.component;

import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundOutcome;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeCoreGateway;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lands one adaptive round batch as a conversation sample through the existing
 * eval-set publish door ({@code /internal/judge/evalset/publish}), so the turn
 * sequence can be replayed for regression and quality accounting without
 * re-asking a model. No second storage is created.
 *
 * <p>Each batch publishes its own evidence as a new set version holding that
 * single sample: the versions themselves are the history, and a
 * read-modify-write union would lose rows when two batches publish at the same
 * time. A batch that ran no usable turn publishes nothing — an empty set
 * version is rejected by the door anyway.
 */
@Component
public class AdaptiveRoundEvidencePublisher {

    /** Conversation evidence set; the door versions it per publish. */
    public static final String SET_NAME = "adaptive-round-conversation";

    /** Origin value accepted by the eval-set source whitelist. */
    public static final String SOURCE = "ai-generated";

    /** Generation lineage anchor; the task id keeps each batch traceable. */
    public static final String BATCH_PREFIX = "adaptive-round:";

    private final JudgeCoreGateway core;

    public AdaptiveRoundEvidencePublisher(JudgeCoreGateway core) {
        this.core = core;
    }

    /**
     * Publish the batch's turn sequence as one sample.
     *
     * @param taskId   generation task the evidence belongs to
     * @param outcome  finished batch (terminal reason, rounds, per-round rows)
     * @param expected expectation the conversation case is judged against
     * @return true when a new set version was published, false when the batch
     *         carried no usable turn and nothing was sent
     */
    public boolean publish(long taskId, AdaptiveRoundOutcome outcome, String expected) {
        if (outcome == null || outcome.events().isEmpty()) {
            return false;
        }
        boolean anyAnswer = outcome.events().stream()
                .anyMatch(event -> event.answer() != null && !event.answer().isBlank());
        String transcript = outcome.transcript();
        if (!anyAnswer || transcript.isBlank()) {
            return false;
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("input", transcript);
        row.put("expected", expected);
        row.put("referenceDocs", List.of());
        row.put("source", SOURCE);
        row.put("sensitive", 0);
        row.put("genBatch", BATCH_PREFIX + taskId);
        core.publishSamples(SET_NAME, List.of(row), null);
        return true;
    }
}
