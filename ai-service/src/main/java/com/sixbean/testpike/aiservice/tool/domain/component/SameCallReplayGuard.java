package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Same-call replay guard (dialog loop guard set ①): once a tool has served a
 * successful result for one exact call shape (tool name + canonicalized
 * arguments) inside the current run, the identical call never reaches the
 * tool door again — the first result is replayed verbatim with a note so the
 * model stops re-asking. Live evidence: one dialog turn issued fourteen tool
 * calls of which several were literal duplicates of an earlier successful
 * lookup, each duplicate burning a provider round.
 * <p>Deliberate boundaries: only SUCCESSFUL results are recorded. Repeated
 * FAILURES stay on the stall-reflection route (StallFingerprintGuard) whose
 * frame forces a strategy change — replaying a failure verbatim would hide
 * the escalation the model needs. Different argument spellings of the same
 * query still dispatch until they canonicalize to one key (whitespace and
 * JSON member order are neutralized). Pure in-memory per-run state, one
 * instance per ReAct run (identical posture to the stall guard); the switch
 * arrives from K8 {@code ai.tool.fc-dedup.enabled} via {@link FcDedupPolicy}
 * at run start, so a hot update lands on the next run.
 */
public final class SameCallReplayGuard {

    /** K8 switch key (shipped enabled; resolved by the wiring policy). */
    public static final String KEY_ENABLED = "ai.tool.fc-dedup.enabled";

    /** Appended to every replayed payload so the model reads the dedup fact. */
    static final String REPLAY_NOTE = "\n(dedup: this exact call already ran in this turn with "
            + "identical arguments; the text above is its first result replayed verbatim — answer "
            + "from it or change approach, do not repeat the same call)";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Map<String, String> served = new ConcurrentHashMap<>();

    /** Replay text of an already-served identical call, null when unseen. */
    public String replayContent(String toolName, String callArgs) {
        String content = served.get(normalizedKey(toolName, callArgs));
        return content == null ? null : content + REPLAY_NOTE;
    }

    /** Remember one successful result so later identical calls replay it. */
    public void recordSuccess(String toolName, String callArgs, String content) {
        served.put(normalizedKey(toolName, callArgs), content == null ? "" : content);
    }

    /** Tool name + canonical JSON arguments (member order/whitespace neutral). */
    static String normalizedKey(String toolName, String callArgs) {
        String name = toolName == null ? "?" : toolName;
        if (callArgs == null || callArgs.isBlank()) {
            return name + SEP + "";
        }
        try {
            return name + SEP + canonical(MAPPER.readTree(callArgs));
        } catch (Exception unparsable) {
            return name + SEP + callArgs.trim();
        }
    }

    /** Separator that cannot collide with a tool name or JSON payload text. */
    private static final char SEP = (char) 0;

    /** Deterministic rendering: object members sorted, arrays order-kept. */
    private static String canonical(JsonNode node) {
        if (node.isObject()) {
            TreeMap<String, String> sorted = new TreeMap<>();
            node.properties().forEach(entry -> sorted.put(entry.getKey(), canonical(entry.getValue())));
            return sorted.toString();
        }
        if (node.isArray()) {
            StringBuilder items = new StringBuilder("[");
            for (JsonNode child : node) {
                if (items.length() > 1) {
                    items.append(',');
                }
                items.append(canonical(child));
            }
            return items.append(']').toString();
        }
        return node.toString();
    }
}