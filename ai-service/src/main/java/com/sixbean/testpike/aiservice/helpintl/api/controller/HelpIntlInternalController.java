package com.sixbean.testpike.aiservice.helpintl.api.controller;

import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.aiservice.helpintl.api.dto.HelpIntlTranslateResponse;
import com.sixbean.testpike.aiservice.helpintl.domain.service.HelpIntlTranslateService;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal-only synchronous translation door for the help language completion
 * channel (consumed by core's help read door; no user-facing route here).
 */
@RestController
@RequestMapping("/internal/help-intl")
public class HelpIntlInternalController {

    private final HelpIntlTranslateService helpIntlTranslateService;

    public HelpIntlInternalController(HelpIntlTranslateService helpIntlTranslateService) {
        this.helpIntlTranslateService = helpIntlTranslateService;
    }

    @PostMapping("/translate")
    public Response<HelpIntlTranslateResponse> translate(@RequestBody HelpIntlTranslateRequest request) {
        return Response.builderSuccess(helpIntlTranslateService.translate(request));
    }
}
