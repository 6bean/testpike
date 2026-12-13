package com.sixbean.testpike.aiservice.aichat.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.aiservice.tool.domain.component.ClarifyTool;
import com.sixbean.testpike.aiservice.tool.domain.component.FrameLedgerStreamSink;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Goal-plan finish door : the reconciler turns the
 * plan.propose call of the current turn into the session ledger and answers
 * the runner's plain-text finish with the resume block — exactly
 * {@code ai.chat.goal-reconcile-nudges} times per run (factory 1; key value
 * 0 honestly closes the nudge, a garbage value falls back to 1). A turn that
 * never proposed a plan is left untouched (no cross-turn nagging), garbage
 * proposal bodies write nothing, and the second consult after a nudge lets
 * the finish through with zero further store traffic. The dialog sink seam
 * is covered here too: only the dialog wiring exposes a door, every other
 * surface keeps the legacy null answer.
 */
class GoalPlanReconcilerTest {

    private static final long SESSION_ID = 71L;
    private static final int PLAN_VERSION = 1;

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GoalPlanLedgerStore store = new GoalPlanLedgerStore(jdbc);
    private final CoreGateway gateway = mock(CoreGateway.class);

    private GoalPlanReconciler underTest() {
        return new GoalPlanReconciler(SESSION_ID, PLAN_VERSION, store, gateway);
    }

    private void stubNoStoredLedger() {
        when(jdbc.queryForList(anyString(), any(MapSqlParameterSource.class), eq(String.class)))
                .thenReturn(List.of());
    }

    private static List<ChatMessage> proposedTurn(String stepsArgsJson) {
        return List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("let me propose a plan first",
                        List.of(new LlmToolCall("call-1", "plan.propose", stepsArgsJson))),
                ChatMessage.tool("call-1", "plan recorded"),
                new ChatMessage("assistant", "that is my whole arrangement"));
    }

    private static final String TWO_STEP_ARGS =
            "{\"steps\":[\"collect requirements\",\"generate cases\"]}";

    @Test
    void proposedPlanWithOpenStepsNudgesOnceThenFinishPasses() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        String nudge = door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS));

        assertNotNull(nudge, "the turn proposed a plan and open steps remain, so the first finish must get a nudge");
        assertTrue(nudge.contains("collect requirements") && nudge.contains("generate cases"),
                "the nudge must name the unfinished steps so the model knows which one to resume");
        assertTrue(nudge.contains("目标账本"), "the nudge is injected as the goal-ledger block, same wording as a resume round"); // no-cjk-keep: cross-file protocol marker from GoalPlanLedger.renderSystemSection section header
    }

    @Test
    void nudgePersistsLedgerOnceAndSecondConsultPassesWithZeroWrites() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        assertNotNull(door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS)));
        verify(jdbc).update(anyString(), any(MapSqlParameterSource.class));

        assertNull(door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS)),
                "once the budget (factory 1) is spent the second finish attempt must pass through");
        verify(jdbc, times(1)).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void zeroBudgetKeyClosesTheNudgeWithoutTouchingTheLedger() {
        when(gateway.getSysConfig(GoalPlanReconciler.KEY_NUDGE_BUDGET)).thenReturn("0");
        GoalPlanReconciler door = underTest();

        assertNull(door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS)),
                "key value 0 means the user explicitly closed the nudge: no injection and no ledger write");

        verify(jdbc, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void garbageBudgetValueFallsBackToOneNudge() {
        when(gateway.getSysConfig(GoalPlanReconciler.KEY_NUDGE_BUDGET)).thenReturn("abc");
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        assertNotNull(door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS)),
                "a garbage value falls back to the factory 1 nudge; a broken config must not lose the goal halfway");
        assertNull(door.takeFinishNudge(proposedTurn(TWO_STEP_ARGS)));
    }

    @Test
    void turnWithoutPlanProposalNeverNudgesOrWrites() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> plainTurn = List.of(
                new ChatMessage("user", "what is the weather today"),
                new ChatMessage("assistant",
                        "理解为 查询天气｜约束 无实时数据源\nI have no access to live weather")); // no-cjk-keep: echo-line fixture pairing the GoalEchoGate first-line markers

        assertNull(door.takeFinishNudge(plainTurn),
                "no plan was proposed this turn, so no nudge is allowed — chasing the user across turns is noise, not resume");
        verifyNoInteractions(jdbc);
    }

    @Test
    void unparsableProposalBodyLandsNothingAndStaysSilent() {
        GoalPlanReconciler door = underTest();

        assertEquals(com.sixbean.testpike.aiservice.llm.pipeline.GoalEchoGate.NUDGE,
                door.takeFinishNudge(proposedTurn("{\"steps\":\"not an array\"")),
                "an unparsable proposal never reaches the plan lane — only the echo lane answers");
        verifyNoInteractions(jdbc);
    }

    @Test
    void unanchoredAssertionWithoutAnyPlanGetsOneEvidenceNudgeAndStaysOffTheLedger() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> assertiveTurn = List.of(
                new ChatMessage("user", "count the test cases"),
                new ChatMessage("assistant", "综上，共有 42 条用例")); // no-cjk-keep: pins the CJK assertive marker asserted by EvidenceAnchorGate.ASSERTIVE_MARKERS that arms the evidence lane

        String nudge = door.takeFinishNudge(assertiveTurn);
        assertNotNull(nudge, "an unanchored assertive finish must receive exactly one verification nudge");
        assertTrue(nudge.contains("42") && nudge.contains("未验证"),
                "the nudge must name the unsourced figure and offer both honest exits (attach an anchor or hedge as unverified)"); // no-cjk-keep: unverified marker emitted by EvidenceAnchorGate.reminder as the cross-file protocol literal

        assertNull(door.takeFinishNudge(assertiveTurn),
                "after the shared budget (ai.chat.goal-reconcile-nudges) is spent the second finish attempt passes");
        verifyNoInteractions(jdbc);
    }

    @Test
    void anchoredFinishNeverConsumesTheDoor() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> anchored = List.of(
                new ChatMessage("user", "count the test cases"),
                new ChatMessage("assistant",
                        "理解为 统计用例数｜约束 以锚定台账为准\n综上，共有 42 条用例 [C1]")); // no-cjk-keep: pins the CJK assertive marker verbatim as the EvidenceAnchorGate detection literal; [C1] is the citation anchor it must parse

        assertNull(door.takeFinishNudge(anchored), "an answer carrying a [C<n>] citation anchor is a qualified finish and must not be disturbed");
        assertNull(door.takeFinishNudge(anchored));
        verifyNoInteractions(jdbc);
    }

    @Test
    void echoLaneFiresOnceOnUnEchoedFinishAndSharesTheNudgeBudget() {
        GoalPlanReconciler door = underTest();
        // Factory-on gate (no stub = missing row = on): an evidence-clean
        // answer that opens without the goal-echo line rides the echo lane
        // exactly once, spending the shared per-run nudge budget.
        List<ChatMessage> unEchoed = List.of(
                new ChatMessage("user", "count the test cases"),
                new ChatMessage("assistant", "综上，共有 42 条用例 [C1]")); // no-cjk-keep: pins the CJK assertive marker verbatim as the EvidenceAnchorGate detection literal

        String nudge = door.takeFinishNudge(unEchoed);
        assertNotNull(nudge, "a citation-valid answer without the echo line still fails the goal-echo requirement");
        assertTrue(nudge.contains("理解为"), "nudge carries the echo format"); // no-cjk-keep: ECHO_LINE protocol marker pair carried verbatim inside GoalEchoGate.NUDGE
        assertNull(door.takeFinishNudge(unEchoed), "echo lane shares the goal-reconcile budget");
        verifyNoInteractions(jdbc);
    }

    @Test
    void echoedFinishPassesTheEchoLaneUntouched() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> echoed = List.of(
                new ChatMessage("user", "count the test cases"),
                new ChatMessage("assistant",
                        "理解为 统计用例数量｜约束 仅当前项目\n综上，共有 42 条用例 [C1]")); // no-cjk-keep: protocol frame with ECHO_LINE marker pair, CJK assertive marker and citation anchor, all parsed verbatim by GoalEchoGate and EvidenceAnchorGate

        assertNull(door.takeFinishNudge(echoed), "with the first-line echo in place the echo lane must stay untouched");
        verifyNoInteractions(jdbc);
    }

    @Test
    void budgetSpentAfterGoalNudgeMarksUnverifiedOnTheLedgerOnce() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();
        List<ChatMessage> unanchoredFinish = List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("let me propose a plan first",
                        List.of(new LlmToolCall("call-1", "plan.propose", TWO_STEP_ARGS))),
                ChatMessage.tool("call-1", "plan recorded"),
                new ChatMessage("assistant", "综上，共有 42 条用例已生成")); // no-cjk-keep: pins the CJK assertive marker asserted by EvidenceAnchorGate.ASSERTIVE_MARKERS

        assertNotNull(door.takeFinishNudge(unanchoredFinish), "the first consult takes the goal-plan resume nudge");

        assertNull(door.takeFinishNudge(unanchoredFinish),
                "once the budget is spent the finish passes, but the unanchored conclusion must stamp the unverified note on the ledger");
        assertNull(door.takeFinishNudge(unanchoredFinish), "the third consult must not write the ledger again (note exactly once)");

        var captor = org.mockito.ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(2)).update(anyString(), captor.capture());
        String noted = String.valueOf(captor.getAllValues().get(1).getValue("steps"));
        assertTrue(noted.contains("未验证"), "the second ledger write must carry the unverified note"); // no-cjk-keep: cross-file protocol marker from GoalPlanLedger.NOTE_UNVERIFIED
        verify(gateway, times(3)).getSysConfig(GoalPlanReconciler.KEY_NUDGE_BUDGET);
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void dialogSinkExposesTheWiredDoorAndPlainSinksKeepLegacyNull() {
        GoalPlanReconciler door = underTest();
        FrameLedgerStreamSink wired = new FrameLedgerStreamSink(gateway, SESSION_ID, 99L,
                null, door);
        assertSame(door, wired.finishReconciler(),
                "the dialog surface must hand the door through to the ReAct finish branch");

        FrameLedgerStreamSink plain = new FrameLedgerStreamSink(gateway, SESSION_ID, 99L);
        assertNull(plain.finishReconciler(),
                "the legacy constructor without a door keeps the legacy finish behaviour byte-for-byte");
    }

    // Clarify-suspension lane : a run that ends on an
    // accepted clarify card never reaches the finish door, so this lane is
    // the only place its proposed plan can reach the ledger — reload and the
    // next "continue" turn read the card back from there.

    private static List<ChatMessage> suspendedTurn(String stepsArgsJson) {
        return List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("plan first, then one clarification",
                        List.of(new LlmToolCall("call-1", "plan.propose", stepsArgsJson),
                                new LlmToolCall("call-2", ClarifyTool.NAME,
                                        "{\"question\":\"which project should this target?\",\"options\":[\"alpha\",\"beta\"]}"))),
                ChatMessage.tool("call-1", "plan recorded"),
                ChatMessage.tool("call-2", "suspended, waiting for the user to confirm"));
    }

    @Test
    void clarifySuspensionPersistsLedgerWithoutSpendingNudgeBudget() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        door.onRunSuspend(suspendedTurn(TWO_STEP_ARGS));

        verify(jdbc, times(1)).update(anyString(), any(MapSqlParameterSource.class));
        assertNotNull(door.takeFinishNudge(suspendedTurn(TWO_STEP_ARGS)),
                "the suspension lane journals the ledger without spending the nudge budget — a later normal finish must still get its nudge");
    }

    @Test
    void clarifySuspensionWithoutAnyProposalWritesNothing() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> plain = List.of(
                new ChatMessage("user", "what is the weather today"),
                new ChatMessage("assistant", "I need one confirmation: which city?"));

        door.onRunSuspend(plain);

        verifyNoInteractions(jdbc);
    }

    @Test
    void zeroBudgetKeyClosesTheSuspensionWriteToo() {
        when(gateway.getSysConfig(GoalPlanReconciler.KEY_NUDGE_BUDGET)).thenReturn("0");
        GoalPlanReconciler door = underTest();

        door.onRunSuspend(suspendedTurn(TWO_STEP_ARGS));

        verify(jdbc, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    // Wire-alias lane: the provider echoes back the FcWireNames alias of the
    // built-in plan tool (a dotted contract name is not provider-legal), so a
    // finished live transcript only ever carries the wire form. The frame
    // reader resolves it; the ledger reader must resolve it the same way or
    // the session plan silently never persists.
    private static final String WIRE_PLAN_ALIAS = "plan_propose";

    private static List<ChatMessage> wireAliasedFinishTurn(String stepsArgsJson) {
        return List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("let me propose a plan first",
                        List.of(new LlmToolCall("call-1", WIRE_PLAN_ALIAS, stepsArgsJson))),
                ChatMessage.tool("call-1", "plan recorded"),
                new ChatMessage("assistant", "that is my whole arrangement"));
    }

    @Test
    void wireAliasedPlanCallNudgesAndPersistsOnTheFinishLane() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        assertNotNull(door.takeFinishNudge(wireAliasedFinishTurn(TWO_STEP_ARGS)),
                "the transcript carries the provider-echoed wire alias, the ledger reader must resolve it exactly like the frame reader does");
        verify(jdbc, times(1)).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void wireAliasedPlanCallPersistsOnTheSuspensionLane() {
        stubNoStoredLedger();
        GoalPlanReconciler door = underTest();

        door.onRunSuspend(List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("plan first, then one clarification",
                        List.of(new LlmToolCall("call-1", WIRE_PLAN_ALIAS, TWO_STEP_ARGS),
                                new LlmToolCall("call-2", ClarifyTool.NAME,
                                        "{\"question\":\"which project should this target?\",\"options\":[\"alpha\",\"beta\"]}"))),
                ChatMessage.tool("call-1", "plan recorded"),
                ChatMessage.tool("call-2", "suspended, waiting for the user to confirm")));

        verify(jdbc, times(1)).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void strangerWireNameNeverReachesTheLedgerThroughTheAliasLane() {
        GoalPlanReconciler door = underTest();
        List<ChatMessage> stranger = List.of(
                new ChatMessage("user", "please complete the test cases for me"),
                ChatMessage.assistantWithToolCalls("some catalog tool ran",
                        List.of(new LlmToolCall("call-1", "mcp__plan_propose_v2", TWO_STEP_ARGS))),
                ChatMessage.tool("call-1", "done"),
                new ChatMessage("assistant", "that is my whole arrangement"));

        assertEquals(com.sixbean.testpike.aiservice.llm.pipeline.GoalEchoGate.NUDGE,
                door.takeFinishNudge(stranger),
                "a catalog tool whose name merely contains the alias shape must not be mistaken for the built-in plan call — only the echo lane answers");
        verifyNoInteractions(jdbc);
    }
}
