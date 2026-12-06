package com.sixbean.testpike.admin.webelement.infrastructure.remote.client;

import com.sixbean.testpike.admin.webelement.api.dto.CreateWebElementRequest;
import com.sixbean.testpike.admin.webelement.api.dto.CensusPostingBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.HealEvidencePage;
import com.sixbean.testpike.admin.webelement.api.dto.LocateRunBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerLocateTestRequest;
import com.sixbean.testpike.admin.webelement.api.dto.ReferencingCasePage;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerSurveyRequest;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyEventsPage;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyProbeBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyTryBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.TriggerSurveyTryRequest;
import com.sixbean.testpike.admin.webelement.api.dto.SurveyDraftBridgeResult;
import com.sixbean.testpike.admin.webelement.api.dto.WebElementAnchor;
import com.sixbean.testpike.admin.webelement.api.dto.RevisionStormRow;
import com.sixbean.testpike.admin.webelement.api.dto.WebElementHealthRow;
import com.sixbean.testpike.admin.webelement.api.dto.WebElementLedgerView;
import com.sixbean.testpike.admin.webelement.api.dto.WebElementPageGroupView;

import java.util.List;

/**
 * core web-element ledger client (WE batch S0). Read doors serve the ledger
 * page; write doors forward the revision token so the optimistic-lock refusal
 * reaches the browser with its original semantics.
 */
public interface CoreWebElementClient {

    WebElementLedgerView create(CreateWebElementRequest request);

    WebElementLedgerView get(long id);

    List<WebElementLedgerView> list(long projectId, String pageKey);

    List<WebElementPageGroupView> pages(long projectId);

    WebElementLedgerView updateAnchors(long id, List<WebElementAnchor> anchors, int expectedRevision);

    WebElementLedgerView changeState(long id, int targetState, int expectedRevision);

    /** Rename one element; the core door enforces the same-page unique name. */
    WebElementLedgerView rename(long id, String newName, int expectedRevision);

    /**
 * Dispatch one manual page survey (WE-S4 segment P4). Returns the explore
 * session handle the candidate pool will land under. The request shape
 * (method, headers, body, login state, production write confirmation) rides
 * through unchanged; core judges it once.
 */
    SurveyBridgeResult survey(TriggerSurveyRequest request);

    /**
 * Pre-dispatch test door of the survey dialog: sends the edited request once,
 * answers a run token immediately and lands every exchange frame on the test
 * face's own process window. No collection starts and no ledger row is
 * touched; core judges the envelope and the production-write lock.
 */
    SurveyTryBridgeResult surveyTry(TriggerSurveyTryRequest request);

    /** Cursor window of one pre-dispatch test run (project membership guarded). */
    SurveyEventsPage surveyTryProcessEvents(String runToken, long projectId, long cursor,
                                            Integer limit);

    /** Recent test runs of one project, newest first (console revisit list). */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> surveyTryRuns(long projectId,
                                                                          Integer limit);

    /** Audited reveal of one masked value on a test-trail row. */
    com.sixbean.testpike.admin.project.api.dto.TrailRevealView surveyTryRevealField(
            long projectId, long eventId, String field);

    /** Audited read of the unclipped trail behind one over-budget marker. */
    com.sixbean.testpike.admin.project.api.dto.TrailFullTextView surveyTryFullText(
            long projectId, long eventId, int from, Integer limit);

    /**
 * File the census ledger-creation cards of one project .
 * Pending cards only — the generic draft door stays the write path.
 */
    CensusPostingBridgeResult postCensusLedgerDrafts(long projectId);

    /** File the census reference-replacement cards of one project. */
    CensusPostingBridgeResult postCensusScriptRefDrafts(long projectId);

    /** Heal evidence rows of one execution task (report badge surface). */
    HealEvidencePage healEvidenceByTask(long taskId);

    /** Recent heals of one ledger element, newest first, bounded paging. */
    HealEvidencePage healEvidenceByElement(long id, int page, int pageSize);

    /** Bounded page of cases referencing one ledger element (anchor ledger read). */
    ReferencingCasePage referencingCases(long id, int page, int pageSize);

    /**
     * Recent locate runs of one element, newest run first (revisit list of the
     * locate card). Aggregation lives in the shared core window reader; this
     * bridge only carries the element anchor.
     */
    List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView> locateRuns(long elementId, Integer limit);

    /** Survey tail window of one explore session (R62 segment c read door). */
    SurveyEventsPage surveyProcessEvents(long sessionId, long cursor, Integer limit);

    /**
     * Per-anchor tail window of one locate run: addressed by the element row
     * plus the run token minted at dispatch time, so two trials of the same
     * element never share a window. Cursor contract is the shared window
     * reader's, no second read chain.
     */
    SurveyEventsPage locateProcessEvents(long elementId, String runToken, long cursor, Integer limit);


    /**
     * Try-one-request door of one survey session: sends the request the session
     * froze at dispatch time once and answers the outcome family. Frames land
     * on the same survey tail the collection writes.
     */
    SurveyProbeBridgeResult probeSurveySession(long sessionId);

    /**
     * Try-it failure to case draft door: files the request picture of one
     * survey session as a pending case card, stating the answer the result
     * card showed.
     */
    SurveyDraftBridgeResult surveyDraft(long sessionId, int observedStatus);

    /**
     * Locate-test door of one registered element: opens the page once, tries
     * the element's anchors in ledger order and answers the filed run (task id
     * plus tail token). Per-anchor outcomes arrive as frames of that run's own
     * process tail — the request never rides on a page load.
     */
    LocateRunBridgeResult testLocate(TriggerLocateTestRequest request);

    /**
 * Step-health reading per ledger row of the project segment (red/yellow/green
 * column source); a blank page key reads the whole project.
 */
    List<WebElementHealthRow> health(long projectId, String pageKey);

    /** Active revision storms of the project, one card per storming page. */
    List<RevisionStormRow> storms(long projectId);
}
