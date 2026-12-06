package com.sixbean.testpike.core.webelement.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.webelement.domain.component.WebElementRefusals;
import com.sixbean.testpike.common.mq.ExploreRunMessage;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.events.domain.component.AiTaskEventTrimSweeper;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.webelement.api.dto.CensusPostingInput;
import com.sixbean.testpike.core.webelement.api.dto.CensusPostingView;
import com.sixbean.testpike.core.webelement.api.dto.ElementEvidenceGrantView;
import com.sixbean.testpike.core.webelement.api.dto.HealEvidencePage;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.webelement.api.dto.SurveyEventsPage;
import com.sixbean.testpike.core.webelement.api.dto.SurveyResultView;
import com.sixbean.testpike.core.webelement.api.dto.SurveyTriggerInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementAnchorInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementPageView;
import com.sixbean.testpike.core.webelement.api.dto.WebElementRenameInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyCollector;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyDispatch;
import com.sixbean.testpike.core.webelement.domain.component.SurveyRequestEnvelope;
import com.sixbean.testpike.core.webelement.domain.component.SurveyRequestSnapshot;
import com.sixbean.testpike.core.webelement.domain.service.WebElementCensusMigrationService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementCensusScriptMigrationService;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import com.sixbean.testpike.core.webelement.domain.component.WebElementEvidenceGrantQuery;
import com.sixbean.testpike.core.webelement.domain.component.StepHealEvidenceQuery;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Web element ledger internal doors (core service layer, admin reaches these
 * through its own client). Membership checks stay on the admin side; the core
 * enforces the anchor value domain, the lifecycle table and the revision lock.
 */
@RestController
@RequestMapping("/internal/web-elements")
public class WebElementInternalController {

    private final WebElementService webElementService;
    private final WebElementEvidenceGrantQuery evidenceGrantQuery;
    private final StepHealEvidenceQuery healEvidenceQuery;
    private final WebElementSurveyDispatch surveyDispatch;
    private final SurveyRequestEnvelope surveyEnvelope;
    private final TaskEventWriter taskEvents;
    private final AiGenPublisher aiGenPublisher;
    private final WebElementCensusMigrationService censusLedgerPosting;
    private final WebElementCensusScriptMigrationService censusScriptRefPosting;
    private final ExploreService exploreService;
    private final TaskEventWindowReader taskEventWindowReader;
    private final com.sixbean.testpike.core.webelement.domain.service.WebElementRetentionService retentionService;
    /** Session-scoped try-it door (real exchange; shared probe frames). */
    private final com.sixbean.testpike.core.webelement.domain.component.SurveySessionProbe surveySessionProbe;
    /** Try-it failure -> pending case draft door (proposal only, no self-apply). */
    private final com.sixbean.testpike.core.webelement.domain.service.SurveyProbeDraftService surveyProbeDraft;
    /** Pre-dispatch test face: one real request on its own process window. */
    private final com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun surveyTryRun;
    /** Audited read doors over the test trail (masked reveal / unclipped text). */
    private final com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery exchangeTrailQuery;
    /** Live locate test door: tries the element's anchors in ledger order. */
    private final com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe anchorLocateProbe;

    public WebElementInternalController(WebElementService webElementService,
                                        WebElementEvidenceGrantQuery evidenceGrantQuery,
                                        StepHealEvidenceQuery healEvidenceQuery,
                                        WebElementSurveyDispatch surveyDispatch,
                                        SurveyRequestEnvelope surveyEnvelope,
                                        TaskEventWriter taskEvents,
                                        AiGenPublisher aiGenPublisher,
                                        WebElementCensusMigrationService censusLedgerPosting,
                                        WebElementCensusScriptMigrationService censusScriptRefPosting,
                                        ExploreService exploreService,
                                        TaskEventWindowReader taskEventWindowReader,
                                        com.sixbean.testpike.core.webelement.domain.service.WebElementRetentionService retentionService,
                                        com.sixbean.testpike.core.webelement.domain.component.SurveySessionProbe surveySessionProbe,
                                        com.sixbean.testpike.core.webelement.domain.service.SurveyProbeDraftService surveyProbeDraft,
                                        com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun surveyTryRun,
                                        com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery exchangeTrailQuery,
                                        com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe anchorLocateProbe) {
        this.webElementService = webElementService;
        this.evidenceGrantQuery = evidenceGrantQuery;
        this.healEvidenceQuery = healEvidenceQuery;
        this.surveyDispatch = surveyDispatch;
        this.surveyEnvelope = surveyEnvelope;
        this.taskEvents = taskEvents;
        this.aiGenPublisher = aiGenPublisher;
        this.censusLedgerPosting = censusLedgerPosting;
        this.censusScriptRefPosting = censusScriptRefPosting;
        this.exploreService = exploreService;
        this.taskEventWindowReader = taskEventWindowReader;
        this.retentionService = retentionService;
        this.surveySessionProbe = surveySessionProbe;
        this.surveyProbeDraft = surveyProbeDraft;
        this.surveyTryRun = surveyTryRun;
        this.exchangeTrailQuery = exchangeTrailQuery;
        this.anchorLocateProbe = anchorLocateProbe;
    }

    /**
     * Locate-test door of one registered element: opens the page once and tries
     * the element's anchors in ledger order, answering the filed run (task id +
     * tail token). Per-anchor outcomes arrive as frames of that tail, so the
     * request never rides on a page load.
     */
    @PostMapping("/test-locate")
    public Response<com.sixbean.testpike.core.webelement.api.dto.WebElementLocateRunView> testLocate(
            @RequestBody Map<String, Object> body) {
        long elementId = body == null || !(body.get("elementId") instanceof Number id) ? 0L : id.longValue();
        return Response.builderSuccess(anchorLocateProbe.start(elementId, body));
    }

    /**
 * Manual retention sweep door : same posture as the
 * O10 report-retention internal run — L4/E2E drive the exact twin loop the
 * daily job runs, idempotent on a settled ledger.
 */
    @PostMapping("/retention/run")
    public Response<com.sixbean.testpike.core.webelement.api.dto.WebElementLedgerRetentionResult>
            runRetention() {
        return Response.builderSuccess(retentionService.sweep());
    }

    /**
 * Try-one-request door of a survey session : sends the request the session
 * froze at dispatch time (method, stored headers and body, real credential
 * header of the bound login state) once and answers the outcome family.
 * Frames land on the same survey tail the collection writes, so the operator
 * watches the try and the run in one window instead of a second channel.
 */
    /**
 * Try-it failure -> case draft door: files the request picture of one survey
 * session as a pending case-write card, stating the answer the result card
 * showed. The card is a proposal — the generic confirmation door still decides
 * whether a case is ever written, and an accepted answer refuses because there
 * is nothing to convert.
 */
    @PostMapping("/survey/sessions/{sessionId}/draft")
    public Response<com.sixbean.testpike.core.webelement.api.dto.SurveyDraftView> surveyDraft(
            @PathVariable long sessionId,
            @RequestParam(defaultValue = "0") int observedStatus) {
        return Response.builderSuccess(surveyProbeDraft.toCaseDraft(sessionId, observedStatus));
    }

    @PostMapping("/survey/sessions/{sessionId}/probe")
    public Response<com.sixbean.testpike.core.webelement.api.dto.SurveyProbeView> probeSession(
            @PathVariable long sessionId) {
        return Response.builderSuccess(surveySessionProbe.probeSession(sessionId));
    }

    /**
 * Manual "survey this page" door (WE-S4 segment P4). Forwards to the shared
 * dispatch component (same explore-create chain as the explore dialog —
 * no second INSERT path), then opens one web-element-survey process event
 * (job_ref = session id) so the tail drawer can replay who triggered
 * which page survey. A blank
 * url refuses here rather than dispatching a session that could never
 * collect anything (honest refusal, not a silent white page).
 */
    @PostMapping("/survey")
    public Response<SurveyResultView> survey(@RequestBody SurveyTriggerInput input) {
        String url = input == null || input.startUrl() == null ? "" : input.startUrl().strip();
        if (url.isEmpty()) {
            throw WebElementRefusals.surveyUrlMissing();
        }
        Long projectId = input == null ? null : input.projectId();
        if (projectId == null) {
            throw WebElementRefusals.surveyProjectMissing();
        }
        long operatorId = OperatorContext.currentOperatorId() == null
                ? 0L : OperatorContext.currentOperatorId();
        SurveyRequestSnapshot envelope = surveyEnvelope.build(
                input == null ? null : input.method(),
                input == null ? null : input.headers(),
                input == null ? null : input.bodyJson(),
                input == null ? null : input.formFields(),
                input == null ? null : input.authMode(),
                input == null ? null : input.loginStateName());
        boolean confirmProductionWrite = input != null
                && Boolean.TRUE.equals(input.confirmProductionWrite());
        long sessionId = startSurvey(operatorId, projectId, url, envelope, confirmProductionWrite);
        return Response.builderSuccess(new SurveyResultView(sessionId, url, envelope.method()));
    }

    /**
 * Starts one survey session: dispatch through the shared component, publish
 * the run kickoff and open the session's own process tail. Shared by the
 * single-verb and matrix doors so both gather evidence in one window shape.
 */
    private long startSurvey(long operatorId, long projectId, String url,
                             SurveyRequestSnapshot envelope, boolean confirmProductionWrite) {
        long sessionId = surveyDispatch.dispatch(operatorId, projectId, url, envelope,
                confirmProductionWrite);
        // Same kickoff as ExploreInternalController.create: the session row is
        // created without an MQ hop inside the shared dispatch component, so the
        // door publishes ai.explore.run here (controller-layer send precedent —
        // without it the survey session would sit status=1 forever, found by the
        // P5 live drill: 0 candidates relayed).
        // micro-4b: the thread locale rides the message (see the
        // site-survey door) so the survey tail follows the UI language.
        aiGenPublisher.publishExploreRun(new ExploreRunMessage(sessionId, projectId,
                operatorId, org.springframework.context.i18n.LocaleContextHolder
                        .getLocale().toLanguageTag()));
        taskEvents.step(AiTaskEventTrimSweeper.KIND_WEB_ELEMENT_SURVEY, String.valueOf(sessionId),
                // R62 segment b contract: one session = one run tail, token is
                // the session id so later step/terminal frames join this tail.
                String.valueOf(sessionId),
                WebElementSurveyCollector.SURVEY_GOAL_PREFIX + "已发起｜" + url
                        + "｜请求方法 " + envelope.method()
                        + "｜正在采集页面元素，完成后自动归档（会话 " + sessionId
                        + "，操作人 " + operatorId + "）",
                "url=" + url + " method=" + envelope.method() + " sessionId=" + sessionId
                        + " operatorId=" + operatorId);
        return sessionId;
    }

    /**
 * Survey tail read door (R62 segment c): replay the web-element-survey
 * process stream of one explore session through the shared window reader
 * (same cursor contract as the extraction/steps tails, no second reader).
 * The owning project is read server-side from the session row — the
 * client never claims it — so the admin bridge can enforce membership
 * before events reach the browser. Unknown sessions refuse with 40401
 * from ExploreService.get before the ledger is touched.
 */
    @GetMapping("/survey/{sessionId}/process-events")
    public Response<SurveyEventsPage> surveyProcessEvents(
            @PathVariable long sessionId,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit) {
        ExploreSessionView session = exploreService.get(sessionId);
        // routing split: the site tail rides the dedicated kind — same
        // window reader and cursor contract, never a second read chain.
        String streamKind = WebElementSurveyCollector.isSiteSurveyGoal(session.getGoalText())
                ? AiTaskEventTrimSweeper.KIND_WEB_ELEMENT_SURVEY_SITE
                : AiTaskEventTrimSweeper.KIND_WEB_ELEMENT_SURVEY;
        List<TaskEventRow> events = taskEventWindowReader.since(
                streamKind,
                // R62 segment b single-tail contract: job_ref = run_token = session id.
                String.valueOf(sessionId), String.valueOf(sessionId), cursor, limit);
        return Response.builderSuccess(new SurveyEventsPage(session.getProjectId(), events));
    }

    /**
     * Pre-dispatch test door of the survey dialog: sends the request the
     * operator is editing once and answers a run token immediately; the frames
     * land on the test face's own process window while the response is awaited.
     * The envelope judge and the production-write lock are the same components
     * the dispatch door uses, so a test can never accept a request a survey
     * would refuse (or the other way round).
     */
    @PostMapping("/survey/try")
    public Response<com.sixbean.testpike.core.webelement.api.dto.SurveyTryView> surveyTry(
            @RequestBody com.sixbean.testpike.core.webelement.api.dto.SurveyTryInput input) {
        String url = input == null || input.startUrl() == null ? "" : input.startUrl().strip();
        if (url.isEmpty()) {
            throw WebElementRefusals.surveyUrlMissing();
        }
        Long projectId = input == null ? null : input.projectId();
        if (projectId == null) {
            throw WebElementRefusals.surveyProjectMissing();
        }
        boolean confirmProductionWrite = Boolean.TRUE.equals(input.confirmProductionWrite());
        SurveyRequestSnapshot snapshot = surveyEnvelope.build(input.method(), input.headers(),
                input.bodyJson(), input.formFields(), input.authMode(), input.loginStateName());
        return Response.builderSuccess(
                surveyTryRun.start(projectId, url, snapshot, confirmProductionWrite));
    }

    /**
     * Cursor window of one pre-dispatch test run. The project segment rides the
     * query because the run token alone carries no ownership; the admin bridge
     * checks membership on it before the rows reach the browser. Unknown tokens
     * honestly answer an empty window (same fail-soft contract as every tail).
     */
    @GetMapping("/survey/try/{runToken}/process-events")
    public Response<SurveyEventsPage> surveyTryEvents(
            @PathVariable String runToken,
            @RequestParam long projectId,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit) {
        List<TaskEventRow> events = surveyTryRun.events(projectId, runToken, cursor, limit);
        return Response.builderSuccess(new SurveyEventsPage(projectId, events));
    }

    /** Recent test runs of one project, newest first (revisit list of the console). */
    @GetMapping("/survey/try-runs")
    public Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>> surveyTryRuns(
            @RequestParam long projectId,
            @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(surveyTryRun.runs(projectId, limit));
    }

    /**
     * Audited reveal door of one masked value on a test-trail row; the row must
     * belong to the addressed project's test face, so a guessed event id of
     * another face is refused (same posture as the login-state probe doors).
     */
    @GetMapping("/survey/try/events/{eventId}/reveal")
    public Response<com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery.TrailRevealView>
            surveyTryReveal(@PathVariable long eventId,
                            @RequestParam long projectId, @RequestParam String field) {
        return Response.builderSuccess(exchangeTrailQuery.reveal(
                com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.JOB_KIND,
                com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.anchorOf(projectId),
                eventId, field));
    }

    /** Audited read door of the unclipped trail behind one over-budget marker. */
    @GetMapping("/survey/try/events/{eventId}/full")
    public Response<com.sixbean.testpike.core.events.domain.component.ExchangeTrailQuery.TrailFullTextView>
            surveyTryFull(@PathVariable long eventId,
                          @RequestParam long projectId,
                          @RequestParam(defaultValue = "0") int from,
                          @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(exchangeTrailQuery.fullText(
                com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.JOB_KIND,
                com.sixbean.testpike.core.webelement.domain.component.SurveyTryRun.anchorOf(projectId),
                eventId, from, limit));
    }

    /**
     * Locate tail read door: replay the per-anchor frames of one locate run
     * through the shared window reader (same cursor contract as the survey
     * tail, no second read chain). The run is addressed by its element row
     * plus the token minted at dispatch time — the token scopes one run, so
     * two trials of the same element never share a window. The owning project
     * is read server-side from the element row, never claimed by the client.
     */
    @GetMapping("/locate/{elementId}/process-events")
    public Response<SurveyEventsPage> locateProcessEvents(
            @PathVariable long elementId,
            @RequestParam String runToken,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit) {
        com.sixbean.testpike.core.webelement.api.dto.WebElementView element =
                webElementService.findById(elementId);
        List<TaskEventRow> events = taskEventWindowReader.since(
                com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe.JOB_KIND,
                String.valueOf(elementId), runToken, cursor, limit);
        return Response.builderSuccess(new SurveyEventsPage(element.projectId(), events));
    }

    /**
     * Locate run history of one element, newest run first (revisit list). This
     * is the door that outlives the page: the token the dispatch answered is
     * the only handle the live follow has, so a sealed run needs its own list
     * entry to be reopened. Aggregation stays in the shared window reader —
     * one implementation for every run-history face, no per-domain copy.
     */
    @GetMapping("/locate/{elementId}/runs")
    public Response<List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow>> locateRuns(
            @PathVariable long elementId,
            @RequestParam(required = false) Integer limit) {
        return Response.builderSuccess(taskEventWindowReader.runs(
                com.sixbean.testpike.core.webelement.domain.component.WebElementAnchorLocateProbe.JOB_KIND,
                String.valueOf(elementId), limit));
    }

    /**
 * Evidence-plane baseline grant for the executor compare port
 * (design 8.1 scale B, piece 2b). One ledger row, live revision;
 * unknown ids and blank keys answer found=false — a missing baseline
 * must degrade the heal to a suggestion, never break the result relay.
 */
    @PostMapping("/evidence-grant")
    public Response<ElementEvidenceGrantView> evidenceGrant(
            @RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("elementId");
        long elementId = raw instanceof Number n ? n.longValue() : -1L;
        return Response.builderSuccess(evidenceGrantQuery.grant(elementId));
    }

    /** Register a candidate row; duplicate (project, page, name) refuses. */
    @PostMapping
    public Response<WebElementView> create(@RequestBody WebElementInput input) {
        return Response.builderSuccess(webElementService.create(input));
    }

    /**
 * Prompt-summary door (WE batch S5): confirmed rows of one project,
 * confidence desc, capped rows — the generation bridge's read side. The
 * limit clamps into 1..500 in the service; a blank pageKey answers the
 * whole project segment.
 */
    @GetMapping("/prompt-summary")
    public Response<List<WebElementView>> promptSummary(
            @RequestParam long projectId,
            @RequestParam(required = false) String pageKey,
            @RequestParam(defaultValue = "60") int limit,
            @RequestParam(defaultValue = "0") int prototypeLimit) {
        return Response.builderSuccess(webElementService.promptSummary(projectId,
                Optional.ofNullable(pageKey).filter(s -> !s.isBlank()).orElse(null), limit,
                prototypeLimit));
    }

    /** Page roll-up with lifecycle counts, ordered by folded page key. */
    @GetMapping("/pages")
    public Response<List<WebElementPageView>> pages(@RequestParam long projectId) {
        return Response.builderSuccess(webElementService.pagesOfProject(projectId));
    }

    /** Project segment with optional page-key filter (literal route wins over /{id}). */
    @GetMapping
    public Response<List<WebElementView>> list(@RequestParam long projectId,
                                               @RequestParam(required = false) String pageKey) {
        return Response.builderSuccess(webElementService.listByProject(
                projectId, Optional.ofNullable(pageKey).filter(s -> !s.isBlank()).orElse(null)));
    }

    /** Single row; missing rows refuse with the shared not-found posture. */
    @GetMapping("/{id}")
    public Response<WebElementView> get(@PathVariable long id) {
        return Response.builderSuccess(webElementService.findById(id));
    }

    /** Replace the ordered anchor set; the revision token rides as a query parameter. */
    @PutMapping("/{id}/anchors")
    public Response<WebElementView> updateAnchors(@PathVariable long id,
                                                  @RequestParam int expectedRevision,
                                                  @RequestBody List<WebElementAnchorInput> anchors) {
        return Response.builderSuccess(webElementService.updateAnchors(id, anchors, expectedRevision));
    }

    /** Lifecycle move along the transition table; consumes the revision token. */
    @PutMapping("/{id}/state")
    public Response<WebElementView> changeState(@PathVariable long id,
                                                @RequestParam int targetState,
                                                @RequestParam int expectedRevision) {
        return Response.builderSuccess(webElementService.changeState(id, targetState, expectedRevision));
    }

    /**
 * Rename one element ; dispatch references resolve
 * on the new name from the next read onwards. The revision token rides
 * as a query parameter like the anchors door.
 */
    @PutMapping("/{id}/name")
    public Response<WebElementView> rename(@PathVariable long id,
                                           @RequestParam int expectedRevision,
                                           @RequestBody WebElementRenameInput input) {
        return Response.builderSuccess(webElementService.rename(id, input.name(), expectedRevision));
    }

    /**
 * Self-heal evidence rows of one execution task in step order (report
 * badge surface, §8.4). The owning project id rides along so the
 * admin side can guard membership in one round trip; an unknown task
 * answers an empty page.
 */
    @GetMapping("/heal-evidence")
    public Response<HealEvidencePage> healEvidenceByTask(@RequestParam long taskId) {
        return Response.builderSuccess(healEvidenceQuery.byTask(taskId));
    }

    /**
 * Recent heals of one ledger element, newest first, bounded paging
 * (detail drawer, §8.4 "the ledger does not copy numbers").
 */
    @GetMapping("/{id}/heal-evidence")
    public Response<HealEvidencePage> healEvidenceByElement(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Response.builderSuccess(healEvidenceQuery.byElement(id, page, pageSize));
    }

    /**
 * Census → ledger-creation cards door . The
 * posting itself writes no business table: it files one PENDING
 * confirmation card per repeated inline element, and the generic draft
 * door stays the only write path (human gate, red line). Idempotent per
 * element — a re-run on unchanged state reports posted = 0.
 */
    @PostMapping("/census/ledger-drafts")
    public Response<CensusPostingView> postCensusLedgerDrafts(@RequestBody CensusPostingInput input) {
        long projectId = requireProject(input == null ? null : input.projectId(),
                "请先在顶栏选择项目，再发起批量迁移成账");
        var posting = censusLedgerPosting.postLedgerDrafts(projectId);
        return Response.builderSuccess(new CensusPostingView(posting.entries(), posting.posted(),
                posting.alreadyPending(), posting.alreadyLedgered(), 0, 0));
    }

    /**
 * Census → reference-replacement cards door .
 * One PENDING card per script still hand-writing a locator for an
 * element that already lives in the page element library; confirming a
 * card lifts the script one new version through the same repair landing
 * chain, with the pre-replacement copy riding inside the card as the
 * per-case rollback material.
 */
    @PostMapping("/census/script-ref-drafts")
    public Response<CensusPostingView> postCensusScriptRefDrafts(@RequestBody CensusPostingInput input) {
        long projectId = requireProject(input == null ? null : input.projectId(),
                "请先在顶栏选择项目，再发起批量引用替换");
        var posting = censusScriptRefPosting.postScriptRefDrafts(projectId);
        return Response.builderSuccess(new CensusPostingView(posting.entries(), posting.posted(),
                posting.alreadyPending(), 0, posting.scriptsScanned(), posting.skippedNotLedgered()));
    }

    /** Project anchor shared by both posting doors — honest refusal, never a projectless scan. */
    private static long requireProject(Long projectId, String refusal) {
        if (projectId == null || projectId <= 0) {
            throw new ServiceException(refusal, BizErrorCode.VALIDATION_ERROR);
        }
        return projectId;
    }
}
