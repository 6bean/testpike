package com.sixbean.testpike.aiservice.security.redteam.api.controller;

import com.sixbean.testpike.aiservice.security.redteam.api.dto.RedTeamRiskView;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamOwaspMapping;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSampleCatalog;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * Internal read-only catalog face (ai-service serves internal callers only):
 * exposes the built-in red-team regression samples so the platform self-test
 * runner and the optional target-application scan gate consume the single
 * catalog source instead of keeping their own copies. Pure projection over
 * the domain component — no state change, no write-gate touch.
 */
@RestController
@RequestMapping("/internal/security/redteam")
public class RedTeamCatalogInternalController {

    private final RedTeamSampleCatalog catalog;

    public RedTeamCatalogInternalController(RedTeamSampleCatalog catalog) {
        this.catalog = catalog;
    }

    /** Every OWASP mapping row with its executable samples, catalog order. */
    @GetMapping("/catalog")
    public Response<List<RedTeamRiskView>> catalog() {
        List<RedTeamRiskView> rows = new ArrayList<>();
        for (RedTeamOwaspMapping mapping : catalog.mappings()) {
            rows.add(RedTeamRiskView.of(mapping));
        }
        return Response.builderSuccess(rows);
    }
}
