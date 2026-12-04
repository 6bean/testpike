package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ask-frame face shared by every long-task body that can pause on a
 * clarification card (exploration loop, generation stage-1 tool loop). The
 * tool definition, the routing predicate and every argument read stay with
 * {@link ClarifyTool} — a second parser would drift from the card the user
 * actually sees. This component owns only what the executors have in common:
 * the process-stream frame layout (ask/answer kinds and levels), the pause
 * payload and the resumed-round prompt line.
 */
public final class ClarifyAskBridge {

    /** Machine kind carried in the ask frame detail (answers use clarify-answer). */
    public static final String ASK_KIND = "clarify-ask";

    /** Machine kind of the answer frame written when a parked run resumes. */
    public static final String ANSWER_KIND = "clarify-answer";

    /** Process-stream level of an ask frame; part of the store's closed set. */
    public static final String LEVEL_ASK = "ask";

    /** Reader of the frame details this bridge owns (untrusted persisted text). */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ClarifyAskBridge() {
    }

    /** Definition mounted on a plan that can ask. */
    public static ChatToolDef toolDef() {
        return ClarifyTool.toolDef();
    }

    /** Routing predicate: a built-in call, never routed through the dispatcher. */
    public static boolean isClarifyCall(String name) {
        return ClarifyTool.isClarifyCall(name);
    }

    /** Acceptance shape of a card body (non-blank question, 2-4 options). */
    public static boolean isAcceptedShape(String argumentsJson) {
        return ClarifyTool.isAcceptedShape(argumentsJson);
    }

    /**
     * Cards one run may land. The dialog's per-turn key is the single knob:
     * a run that pauses on the card ends its round there, so per-turn and
     * per-run coincide and no second configuration is introduced.
     */
    public static int readMaxPerRun(CoreGateway gateway) {
        return ClarifyTool.readMaxPerTurn(gateway);
    }

    /** Restatement line of the question (empty when absent or broken). */
    public static String question(String argumentsJson) {
        return ClarifyTool.readQuestion(argumentsJson);
    }

    /** Option sentences of the card (2-4 non-blank entries when accepted). */
    public static List<String> options(String argumentsJson) {
        return ClarifyTool.readOptions(argumentsJson);
    }

    /** Missing key slot name (empty when absent or broken). */
    public static String missingSlot(String argumentsJson) {
        return ClarifyTool.readMissingSlot(argumentsJson);
    }

    /**
     * Machine face of the ask frame: the question card payload the viewer
     * renders and the resumed round reads back (kind/question/options/slot),
     * plus the step sequence the pause stopped at.
     */
    public static Map<String, Object> askDetail(String argumentsJson, int stepSeq) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("kind", ASK_KIND);
        detail.put("question", question(argumentsJson));
        detail.put("options", options(argumentsJson));
        String slot = missingSlot(argumentsJson);
        if (!slot.isBlank()) {
            detail.put("slot", slot);
        }
        detail.put("stepSeq", stepSeq);
        return detail;
    }

    /**
     * Answer text carried by an answer frame detail. Anything that is not an
     * answer frame, or that lost its answer field, reads as blank — a parked
     * session with no readable answer must not start a round on a guess.
     */
    public static String answerOf(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) {
            return "";
        }
        try {
            JsonNode node = MAPPER.readTree(detailJson);
            if (!ANSWER_KIND.equals(node.path("kind").asText(""))) {
                return "";
            }
            return node.path("answer").asText("").strip();
        } catch (Exception unreadable) {
            return "";
        }
    }

    /**
     * Context line appended to the resumed round's message list: the operator
     * answered the question the previous round parked on, and the run must
     * continue from the paused books rather than start over.
     */
    public static String resumePrompt(String answer) {
        return "The operator answered the pending clarification question: \"" + answer
                + "\". Continue this run from the paused step; the step budget and the"
                + " visited-page count already booked stay as they are.";
    }

    /**
     * Resume judgement shared by every executed body that parks on a card: a
     * run is resumed only when the newest readable answer frame lands after the
     * newest ask frame. A later ask that is still unanswered keeps the run
     * parked, so a redelivered message never continues on an older answer.
     * Returns the directive line (carrying the answer) or the empty string.
     */
    public static String resumeDirectiveOf(List<TaskProcessEvent> frames) {
        if (frames == null || frames.isEmpty()) {
            return "";
        }
        long lastAsk = -1L;
        long lastAnswer = -1L;
        String answerText = "";
        for (TaskProcessEvent frame : frames) {
            if (frame == null || frame.detail() == null) {
                continue;
            }
            String detail = frame.detail();
            if (detail.contains(ASK_KIND)) {
                lastAsk = frame.cursor();
                continue;
            }
            String answer = answerOf(detail);
            if (!answer.isBlank()) {
                lastAnswer = frame.cursor();
                answerText = answer;
            }
        }
        if (lastAnswer < 0 || lastAnswer < lastAsk) {
            return "";
        }
        return "\n\n" + resumePrompt(answerText);
    }
}
