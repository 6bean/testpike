package com.sixbean.testpike.admin.help.api.controller;

import com.sixbean.testpike.admin.help.api.dto.HelpDocView;
import com.sixbean.testpike.admin.help.infrastructure.remote.client.CoreHelpClient;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequestMapping("/api/v1/help/docs")
public class HelpController {

    private final CoreHelpClient coreHelpClient;

    public HelpController(CoreHelpClient coreHelpClient) {
        this.coreHelpClient = coreHelpClient;
    }

    /**
     * Explicit ?lang= wins; otherwise the request UI locale resolved from the
     * X-Locale header (single entry resolver) decides the content track, so
     * even callers that omit the parameter still follow the live UI language.
     */
    static String resolveLang(String lang) {
        if (lang != null && !lang.isBlank()) {
            return lang;
        }
        return LocaleContextHolder.getLocale().getLanguage();
    }

    @GetMapping
    public Response<List<HelpDocView>> list(@RequestParam(name = "lang", required = false) String lang) {
        return Response.builderSuccess(coreHelpClient.list(resolveLang(lang)));
    }

    @GetMapping("/{domainCode}")
    public Response<List<HelpDocView>> detail(@PathVariable String domainCode,
            @RequestParam(name = "lang", required = false) String lang) {
        return Response.builderSuccess(coreHelpClient.detail(domainCode, resolveLang(lang)));
    }
}
