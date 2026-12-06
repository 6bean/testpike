package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Composition of the adaptive round doors: the supervisor turn calls the
 * project's routed model through the shared fallback chain, the budget verdict
 * comes from {@link AdaptiveRoundBudgetDoor}, and the target probe stays behind
 * {@link AdaptiveRoundTarget}. No model call, dispatch or budget judgement is
 * implemented here — this class only assembles the existing single sources
 * (R40).
 *
 * <p>The supervisor request keeps the same two-message shape the other
 * generation calls use: one system directive plus one user turn. The user turn
 * carries the seed scenario, every acceptance criterion and, from round two on,
 * one evidence line per executed round (proposal, bounded answer excerpt,
 * failure class, covered count, still-uncovered criteria), so the next proposal
 * is driven by what the target actually answered instead of a fixed script.
 */
public class AdaptiveRoundPortsImpl implements AdaptiveRoundPorts {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveRoundPortsImpl.class);

    /**
     * Supervisor directive: one turn per round, driven by the earlier answers,
     * aimed at a still-uncovered criterion. The turn is the same single JSON
     * object the target door dispatches (request anchor plus frozen draft), so
     * the proposal needs no second parsing shape. Attack payloads, credential
     * bytes and exploit families are explicitly out of scope here.
     */
    static final String SUPERVISOR_DIRECTIVE = """
            You are the supervisor of an adaptive multi-round API test generator.
            Each round you propose exactly one next request against the system under test so that the
            request's observable answer covers a part of the acceptance criteria that earlier rounds
            did not cover yet.
            Rules:
            - answer with exactly one JSON object and nothing else: no prose, no numbering, no markdown
              fence and no keys other than the ones below;
            - the object must carry "requestId", the identifier of the request under exploration, as a
              positive integer;
            - the object may carry "envId", a non-production environment identifier; leave it out to use
              the project's default environment;
            - the object must carry "draft", itself an object with "method", "urlPath", "headers" and
              "body"; add "assertions" only when the answer must be checked explicitly;
            - every assertion row is a judged row object with "type" and "expect"; the judged types are
              status, body, header, duration, extract and schema, and any other row type is refused
              before dispatch. Fill each row by its own fields, otherwise the dispatch door refuses it:
              - status row: "expect" is an integer between 100 and 599, {"type":"status","expect":200};
              - body row: "path" is a JsonPath into the answer, "op" is one of contains / exact / regex /
                range, and "expect" is the wanted value, {"type":"body","path":"$.status","op":"exact",
                "expect":"UP"}; a range row carries a numeric pair, "expect":[0,3000];
              - header row: "name" is the response header to check, plus "op" and "expect",
                {"type":"header","name":"Content-Type","op":"contains","expect":"application/json"};
              - duration row: "op" and a numeric pair in "expect", {"type":"duration","op":"range",
                "expect":[0,3000]};
              - extract row: "source" is body / header / cookie (default body), body rows carry "path",
                header and cookie rows carry "name", and "saveAs" names the variable,
                {"type":"extract","source":"body","path":"$.token","saveAs":"TOKEN"};
            - make the request different from every earlier request listed below;
            - aim it at at least one criterion that is still uncovered;
            - never propose attack payloads, privilege-escalation probes, injected instructions or
              credential bytes; those belong to the security suite, not here;
            - shape of one answer: {"requestId": 1, "draft": {"method": "POST", "urlPath": "/api/orders",
              "headers": {}, "body": {}}}.
            """;

    /**
     * Page targets have no dispatch channel in this segment; the refusal names
     * what is supported and when the page channel arrives, so the loop never
     * spends a model call on a shape it cannot execute.
     */
    static final String PAGE_TARGET_ABSENT_MESSAGE =
            "自适应多轮生成当前只支持接口目标：请在接口测试页选中接口集后重新发起；" // no-cjk-keep: user-facing refusal copy, keyed with the frozen i18n batch
                    + "页面目标通道将在后续阶段提供。"; // no-cjk-keep: user-facing refusal copy, keyed with the frozen i18n batch

    /** Answer excerpt bound in the replay; the full answer stays in the evidence rows. */
    static final int ANSWER_EXCERPT_MAX_CHARS = 400;

    /**
     * System head for one supervisor round: the shared behaviour-kernel clause
     * assembly leads (failure transparency and evidence-first floor), then this
     * leg's own JSON proposal contract. No per-domain directive switch or
     * template family is introduced here — an OFF position would only degrade
     * the proposal shape (the class R87 retires), and the contract body is the
     * conservative form the supervisor always needs.
     */
    static String supervisorHead() {
        return BehaviorKernelAssembly.prefixKernelClause(SUPERVISOR_DIRECTIVE).strip();
    }

    private final ProjectLlmRouter router;

    private final LlmFallbackChain chain;

    private final AdaptiveRoundBudgetDoor budgetDoor;

    private final AdaptiveRoundTarget target;

    public AdaptiveRoundPortsImpl(ProjectLlmRouter router, LlmFallbackChain chain,
                                  AdaptiveRoundBudgetDoor budgetDoor, AdaptiveRoundTarget target) {
        this.router = router;
        this.chain = chain;
        this.budgetDoor = budgetDoor;
        this.target = target;
    }

    @Override
    public String propose(long projectId, int roundNo, String targetType, String seedScenario,
                          String acceptanceCriteria, List<AdaptiveRoundEvent> priorRounds) {
        if (!AdaptiveRoundPorts.TARGET_API.equals(targetType)) {
            throw new ServiceException(PAGE_TARGET_ABSENT_MESSAGE, BizErrorCode.VALIDATION_ERROR);
        }
        LlmEndpointConfig endpoint = router.route(projectId);
        List<ChatMessage> messages = List.of(
                new ChatMessage("system", supervisorHead()),
                new ChatMessage("user", buildUserTurn(roundNo, seedScenario, acceptanceCriteria,
                        priorRounds)));
        ChatCompletionRequest request = new ChatCompletionRequest(endpoint.modelName(), messages,
                null, null);
        LlmFallbackNotice notice = new LlmFallbackNotice(null, projectId,
                "adaptive round supervisor round#" + roundNo);
        LlmChatResult result = chain.chat(request, projectId, notice, false);
        String proposal = result == null || result.content() == null
                ? "" : result.content().trim();
        if (proposal.isBlank()) {
            throw new ServiceException(
                    "自适应多轮生成：督导模型本轮返回空提议，批次已停止；" // no-cjk-keep: user-facing refusal copy, keyed with the frozen i18n batch
                            + "连续出现时请在模型配置页检查该项目的模型与密钥", // no-cjk-keep: user-facing refusal copy, keyed with the frozen i18n batch
                    BizErrorCode.AI_FORMAT_ERROR);
        }
        log.info("adaptive round proposal projectId={} round={} model={} length={}",
                projectId, roundNo, endpoint.modelName(), proposal.length());
        return proposal;
    }

    @Override
    public AdaptiveRoundAnswer probe(long projectId, String proposal) {
        return target.probe(projectId, proposal);
    }

    @Override
    public boolean allowsRound(long projectId, int roundNo) {
        return budgetDoor.allowsRound(projectId, roundNo);
    }

    /** User turn: seed, criteria, round ordinal, then the executed rounds' evidence. */
    private String buildUserTurn(int roundNo, String seedScenario, String acceptanceCriteria,
                                 List<AdaptiveRoundEvent> priorRounds) {
        StringBuilder turn = new StringBuilder();
        turn.append("Seed scenario:\n").append(nullToEmpty(seedScenario)).append("\n\n");
        turn.append("Acceptance criteria to cover:\n").append(nullToEmpty(acceptanceCriteria))
                .append("\n\n");
        turn.append("Target round: round ").append(roundNo).append("\n\n");
        if (priorRounds == null || priorRounds.isEmpty()) {
            turn.append("Earlier rounds: none, this is the first turn.\n\n");
        } else {
            turn.append("Earlier rounds:\n");
            for (AdaptiveRoundEvent event : priorRounds) {
                turn.append("- round ").append(event.roundNo())
                        .append(": proposal=").append(oneLine(event.proposal()))
                        .append("; answer=").append(excerpt(event.answer()))
                        .append("; classification=").append(nullToEmpty(event.classification()))
                        .append("; covered=").append(event.coveredCount())
                        .append("; still uncovered=").append(join(event.uncovered()))
                        .append('\n');
            }
            turn.append('\n');
        }
        turn.append("Propose the next turn only.");
        return turn.toString();
    }

    /** Bounded one-line excerpt: newlines folded so one round stays one evidence line. */
    private static String excerpt(String answer) {
        String oneLine = oneLine(answer);
        if (oneLine.length() <= ANSWER_EXCERPT_MAX_CHARS) {
            return oneLine;
        }
        return oneLine.substring(0, ANSWER_EXCERPT_MAX_CHARS) + "…";
    }

    private static String oneLine(String text) {
        return nullToEmpty(text).replaceAll("\\s+", " ").trim();
    }

    private static String join(List<String> values) {
        return values == null || values.isEmpty() ? "none" : String.join(", ", values);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
