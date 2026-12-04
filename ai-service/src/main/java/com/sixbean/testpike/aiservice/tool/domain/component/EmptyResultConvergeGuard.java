package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Empty-result convergence guard (dialog loop guard set ). Successive tool
 * results that carry no records are the one loop shape the same-call replay
 * guard cannot see: every call differs, every call answers nothing, and the
 * model keeps scanning entry after entry. Live evidence: one turn walked four
 * metadata entries and two catalog reads before giving up, burning provider
 * rounds on sources that never held the record asked for.
 * <p>Contract: count consecutive EMPTY successes per run; when the streak
 * reaches the K8 bar the guard fires exactly once and returns a reason line
 * naming the entries already tried, what they cannot supply, and the next
 * step the answer must name. The loop then closes the tool list for the rest
 * of the turn, so the next provider call can only answer — no silent
 * scanning. A non-empty success or any failure resets the streak (failures
 * keep their own stall-reflection route). Pure per-run state, one instance
 * per ReAct run, bar resolved from {@code ai.tool.empty-result-converge.max}
 * at run start so a hot update lands on the next run.
 */
public final class EmptyResultConvergeGuard {

    /** K8 bar key: consecutive empty successes before the turn converges. */
    public static final String KEY_MAX = "ai.tool.empty-result-converge.max";

    /** Shipped bar (two empty results already prove the source is dry). */
    public static final int DEFAULT_MAX = 2;

    /** Upper bound honoured from the config row (junk values fall back). */
    private static final int MAX_CEILING = 10;

    /** Names kept for the reason line (bounded, oldest first). */
    private static final int TRIED_CAP = 8;

    /** Keys whose empty array means "no records" in a tool payload. */
    private static final Set<String> RECORD_KEYS = Set.of(
            "rows", "items", "results", "records", "entries", "matches", "list", "data");

    /** Keys whose zero count means "no records". */
    private static final Set<String> COUNT_KEYS = Set.of("total", "count", "totalCount", "hits");

    /** Zero-hit marker emitted by the catalog retrieval door. */
    static final String NO_MATCH_MARKER = "__no_match__";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final int max;
    private final List<String> tried = new ArrayList<>();
    private int streak;
    private boolean fired;

    public EmptyResultConvergeGuard(int max) {
        this.max = max < 1 ? DEFAULT_MAX : Math.min(max, MAX_CEILING);
    }

    public int max() {
        return max;
    }

    /** Whether the turn already converged (tool list stays closed). */
    public boolean fired() {
        return fired;
    }

    /**
     * Records one outcome; returns true the first time the streak reaches the
     * bar. Failures and non-empty payloads reset the streak and never fire.
     */
    public boolean record(ToolCallOutcome outcome) {
        if (outcome == null || !outcome.success() || !isEmptyResult(outcome.content())) {
            streak = 0;
            return false;
        }
        streak++;
        String name = outcome.toolName() == null ? "?" : outcome.toolName();
        if (tried.size() < TRIED_CAP) {
            tried.add(name);
        }
        if (streak >= max && !fired) {
            fired = true;
            return true;
        }
        return false;
    }

    /** Entries tried (in call order, capped) - the reason line names them. */
    public List<String> tried() {
        return List.copyOf(tried);
    }

    /**
     * Reason line handed to the model as a system message once the bar is
     * reached: entries tried, what is missing, and the next step the answer
     * must name instead of scanning further.
     */
    public String reasonLine() {
        String entries = tried.isEmpty() ? "none" : String.join(", ", tried);
        return "(empty-result convergence: the last " + streak + " tool results in this turn "
                + "carried no records; entries tried = " + entries + "; these entries cannot "
                + "supply the record the question needs. Tool calls are closed for this turn - "
                + "answer from what is already known, state which material is missing, and name "
                + "the next step (which entry to open or which material to attach).)";
    }

    /**
     * Whether one successful payload carries no records. Conservative single
     * source: only structurally empty payloads count (empty record array,
     * zero count, blank body, or the catalog zero-hit marker), so a payload
     * with prose but no array is never mistaken for dry.
     */
    static boolean isEmptyResult(String content) {
        if (content == null || content.isBlank()) {
            return true;
        }
        String body = content.trim();
        if (body.contains(NO_MATCH_MARKER)) {
            return true;
        }
        try {
            return isEmptyNode(MAPPER.readTree(body));
        } catch (Exception notJson) {
            return false;
        }
    }

    /** True when every record-bearing member of the node is empty. */
    private static boolean isEmptyNode(JsonNode node) {
        if (node == null || node.isNull()) {
            return true;
        }
        if (node.isArray()) {
            return node.isEmpty();
        }
        if (!node.isObject()) {
            return false;
        }
        boolean sawRecordMember = false;
        boolean sawContent = false;
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            JsonNode value = field.getValue();
            if (RECORD_KEYS.contains(field.getKey())
                    && (value.isArray() || value.isObject())) {
                sawRecordMember = true;
                if (!isEmptyNode(value)) {
                    return false;
                }
                continue;
            }
            if (COUNT_KEYS.contains(field.getKey()) && value.isNumber()) {
                sawRecordMember = true;
                if (value.asLong() > 0) {
                    return false;
                }
                continue;
            }
            if (!value.isNull()) {
                sawContent = true;
            }
        }
        // A payload made only of nested record members is dry when all are;
        // a payload with no record member at all is not judged empty here.
        return sawRecordMember && !sawContent;
    }
}
