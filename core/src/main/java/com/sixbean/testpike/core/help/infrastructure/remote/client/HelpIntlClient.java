package com.sixbean.testpike.core.help.infrastructure.remote.client;

import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateResponse;

/**
 * Outbound door from core to the ai-service help language-completion endpoint.
 * Kept as an interface so the read-side trigger speaks the capability, not the
 * transport (the HTTP shape lives in the Rest implementation).
 */
public interface HelpIntlClient {

    HelpIntlTranslateResponse translate(HelpIntlTranslateRequest request);
}
