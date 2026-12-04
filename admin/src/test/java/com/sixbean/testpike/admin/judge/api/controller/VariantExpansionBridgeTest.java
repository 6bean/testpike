package com.sixbean.testpike.admin.judge.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocumentClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.judge.api.dto.QaGenEventView;
import com.sixbean.testpike.admin.judge.api.dto.VariantExpandBody;
import com.sixbean.testpike.admin.judge.api.dto.VariantStrategyView;
import com.sixbean.testpike.admin.judge.infrastructure.remote.client.CoreJudgeClient;
import com.sixbean.testpike.admin.judge.infrastructure.remote.client.JudgeAiClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bridge contract of the variant-expansion run plane. The admin door only
 * relays: source/strategy/count decisions, the LLM legs and the publication
 * itself are single-source in ai-service, so the bridge must pass the declared
 * project through the ownership guard, forward the submit body with the caller
 * identity, and hand the tail window back on the SAME event view the
 * question-generation lane already uses (one frontend decoder, no second
 * stream shape).
 */
class VariantExpansionBridgeTest {

    private final JudgeAiClient aiClient = mock(JudgeAiClient.class);
    private final CoreJudgeClient coreClient = mock(CoreJudgeClient.class);
    private final CoreDocumentClient documentClient = mock(CoreDocumentClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final EvalSetController controller =
            new EvalSetController(coreClient, aiClient, documentClient, guard);

    @BeforeEach
    void login() {
        UserContext.set(new CurrentUser(7L, "u", "Name", "Dept", List.of("TEST_LEAD"), 0L, null));
        when(documentClient.get(anyLong())).thenReturn(new DocumentInfoView(
                1L, 11L, "doc", "markdown", null, 0L, null, 1, 0, null, null,
                true, true, true, 0, null, null, null, null));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private VariantExpandBody body() {
        return new VariantExpandBody(11L, "evalset", "regression-set", null,
                List.of("case-variant", "synonym-rewrite"), 12);
    }

    /** The submit door forwards the body plus the caller and echoes the batch id. */
    @Test
    void expansionSubmitDoorRelaysBodyAndOperatorAndEchoesBatchId() {
        when(aiClient.submitExpansion(any(VariantExpandBody.class), eq(7L))).thenReturn("vb-9");

        Response<String> answer = controller.variantExpand(body());

        assertEquals("vb-9", answer.getData());
        verify(aiClient).submitExpansion(body(), 7L);
        verify(guard).assertCanView(any(CurrentUser.class), eq(11L));
    }

    /** Running an expansion is a generation action: it rides the qa-run key. */
    @Test
    void expansionSubmitDoorRequiresTheQaGenRunPermission() {
        assertEquals("perm:judge:qagen:run",
                requiredPermission("variantExpand", VariantExpandBody.class));
    }

    /**
     * The tail window rides the shared event view so the resident drawer
     * renders both job planes with one decoder; a second event record would
     * fork the frontend contract.
     */
    @Test
    void expansionEventsDoorRelaysCursorWindowOnTheSharedEventView() {
        List<QaGenEventView> window = List.of(
                new QaGenEventView(3L, "step", "accepted", null, "2026-11-30T16:00:00"));
        when(aiClient.expansionEvents(eq("vb-9"), eq(0L), any(), eq(7L))).thenReturn(window);

        Response<List<QaGenEventView>> answer = controller.variantExpandEvents("vb-9", 0L, 50);

        assertSame(window, answer.getData());
        verify(aiClient).expansionEvents("vb-9", 0L, 50, 7L);
    }

    /** Reading a run's progress needs the run key too, never an anonymous door. */
    @Test
    void expansionEventsDoorRequiresTheQaGenRunPermission() {
        assertEquals("perm:judge:qagen:run",
                requiredPermission("variantExpandEvents", String.class, long.class, Integer.class));
    }

    /** A null limit must reach ai-service as null so its hot key stays authoritative. */
    @Test
    void expansionEventsDoorPassesNullLimitThroughWithoutInventingADefault() {
        when(aiClient.expansionEvents(any(), anyLong(), any(), anyLong())).thenReturn(List.of());

        controller.variantExpandEvents("vb-9", 0L, null);

        verify(aiClient).expansionEvents("vb-9", 0L, null, 7L);
    }

    /**
     * The strategy list is catalog data the dialog reads before any run
     * exists: the door relays the rows untouched (admin never keeps a second
     * strategy table) and needs only the set-view key, so an operator can
     * inspect what is registered even without the run permission.
     */
    @Test
    void variantStrategiesDoorRelaysTheCatalogRowsUntouched() {
        List<VariantStrategyView> rows = List.of(
                new VariantStrategyView("case-variant", "deterministic",
                        "Flips the letter case of ASCII words.", null, true),
                new VariantStrategyView("synonym-rewrite", "llm",
                        "Model-driven paraphrase.", "ai.judge.variant.synonym-rewrite.enabled",
                        false));
        when(aiClient.variantStrategies(eq(7L))).thenReturn(rows);

        Response<List<VariantStrategyView>> answer = controller.variantStrategies();

        assertSame(rows, answer.getData());
        verify(aiClient).variantStrategies(7L);
    }

    /** Reading the catalog is a view action; running an expansion stays on the run key. */
    @Test
    void variantStrategiesDoorRequiresTheEvalSetViewPermission() {
        assertEquals("perm:judge:evalset:view", requiredPermission("variantStrategies"));
    }

    private String requiredPermission(String methodName, Class<?>... parameterTypes) {
        try {
            Method method = EvalSetController.class.getMethod(methodName, parameterTypes);
            RequirePermission annotation = method.getAnnotation(RequirePermission.class);
            assertNotNull(annotation, "door " + methodName + " must declare a permission key");
            return annotation.value();
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing door " + methodName, e);
        }
    }
}
