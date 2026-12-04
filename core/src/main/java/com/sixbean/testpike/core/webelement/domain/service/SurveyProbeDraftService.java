package com.sixbean.testpike.core.webelement.domain.service;

import com.sixbean.testpike.core.webelement.api.dto.SurveyDraftView;

/** Carries one failed try-it request of a survey session into a case draft. */
public interface SurveyProbeDraftService {

    /**
     * Files the request picture of one survey session as a pending case-write
     * draft card, stating the answer the operator saw.
     *
     * @param sessionId survey session whose frozen request is proposed as a case
     * @param observedStatus the answer family code the result card showed, 0 when unknown
     * @return the draft ledger row id, confirmable through the generic door
     */
    SurveyDraftView toCaseDraft(long sessionId, int observedStatus);
}
