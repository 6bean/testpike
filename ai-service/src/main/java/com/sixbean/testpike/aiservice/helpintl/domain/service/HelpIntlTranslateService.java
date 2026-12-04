package com.sixbean.testpike.aiservice.helpintl.domain.service;

import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateResponse;

/**
 * Synchronous help-content language completion (R82): one provider round turns
 * the authoritative Chinese chapters into the target language, or the request
 * is refused with an honest reason. Nothing is written to tp_help_doc here —
 * persistence is the core read door's single choke point.
 */
public interface HelpIntlTranslateService {

    HelpIntlTranslateResponse translate(HelpIntlTranslateRequest request);
}
