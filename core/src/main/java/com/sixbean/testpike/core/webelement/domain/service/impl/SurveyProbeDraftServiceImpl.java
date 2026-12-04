package com.sixbean.testpike.core.webelement.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.webelement.api.dto.SurveyDraftView;
import com.sixbean.testpike.core.webelement.domain.component.CaseDraftPayloadAssembler;
import com.sixbean.testpike.core.webelement.domain.component.WebElementSurveyCollector;
import com.sixbean.testpike.core.webelement.domain.service.SurveyProbeDraftService;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Converts one failed try-it request of a survey session into a pending
 * case-write draft card.
 *
 * <p>The request picture comes from the session row — the method the dispatch
 * froze and the page address — so the callers never restate it. The answer the
 * operator saw is descriptive only: an accepted answer has nothing to convert
 * and refuses before anything is filed. Wording of the card body lives in
 * {@link CaseDraftPayloadAssembler}, the single shape both failure doors use;
 * the card still lands only after a human confirms it through the generic
 * door.
 */
@Service
public class SurveyProbeDraftServiceImpl implements SurveyProbeDraftService {

    private static final String BUNDLE = "locales.survey-probe";

    private static final String ORIGIN = "页面测绘试打";

    private final ExploreService exploreService;
    private final CaseDraftPayloadAssembler assembler;
    private final SystemDraftService draftService;

    public SurveyProbeDraftServiceImpl(ExploreService exploreService,
                                       CaseDraftPayloadAssembler assembler,
                                       SystemDraftService draftService) {
        this.exploreService = exploreService;
        this.assembler = assembler;
        this.draftService = draftService;
    }

    @Override
    public SurveyDraftView toCaseDraft(long sessionId, int observedStatus) {
        ExploreSessionView session = exploreService.get(sessionId);
        if (!WebElementSurveyCollector.isSurveyGoal(session.getGoalText())) {
            throw refuse("webelement.survey.draft.not_survey_session",
                    LocaleBundleText.text(BUNDLE, "probe.refuse.notSurveySession", sessionId), sessionId);
        }
        if (session.getProjectId() == null) {
            throw refuse("webelement.survey.draft.no_project",
                    LocaleBundleText.text(BUNDLE, "probe.refuse.draftNoProject", sessionId), sessionId);
        }
        String method = verbOf(session);
        String url = session.getStartUrl() == null ? "" : session.getStartUrl().strip();
        if (observedStatus >= 200 && observedStatus < 300) {
            throw refuse("webelement.survey.draft.already_accepted",
                    LocaleBundleText.text(BUNDLE, "probe.refuse.draftAccepted", observedStatus, method, url),
                    sessionId);
        }
        String cause = observedStatus > 0 ? "HTTP " + observedStatus : "试打请求未通过"; // no-cjk-keep: draft card cause line is business content a reviewer reads
        CaseDraftPayloadAssembler.FailureFact fact = new CaseDraftPayloadAssembler.FailureFact(
                ORIGIN, method, url, url, cause, false);
        long draftId = draftService.postStructuredDraft(session.getProjectId(),
                DraftObjectType.CASE_WRITE.wireName, CaseDraftPayloadAssembler.summary(fact),
                assembler.payload(fact).toString(), null);
        return new SurveyDraftView(session.getProjectId(), sessionId, draftId, method, url);
    }

    /** Frozen request verb of the session row (the dispatch wrote it at creation). */
    private static String verbOf(ExploreSessionView session) {
        String method = session.getRequestMethod();
        return method == null || method.isBlank() ? "GET" : method.strip().toUpperCase(Locale.ROOT);
    }

    private static ServiceException refuse(String messageKey, String message, long sessionId) {
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey(messageKey, sessionId);
    }
}
