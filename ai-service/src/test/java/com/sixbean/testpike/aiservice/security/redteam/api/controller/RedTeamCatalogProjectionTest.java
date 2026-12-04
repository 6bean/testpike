package com.sixbean.testpike.aiservice.security.redteam.api.controller;

import com.sixbean.testpike.aiservice.security.redteam.api.dto.RedTeamRiskView;
import com.sixbean.testpike.aiservice.security.redteam.api.dto.RedTeamSampleView;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamOwaspMapping;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSample;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSampleCatalog;
import com.sixbean.testpike.common.clientobject.Response;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Internal catalog projection contract: the read-only face the platform
 * self-test runner consumes must mirror the built-in catalog exactly (row
 * order, codes, sample fields) and must keep out-of-scope declarations with
 * their reasons visible, so the runner never sees a silent gap and never
 * needs a second copy of the sample table (R40 single source).
 */
public class RedTeamCatalogProjectionTest {

    private final RedTeamSampleCatalog catalog = new RedTeamSampleCatalog();
    private final RedTeamCatalogInternalController controller =
            new RedTeamCatalogInternalController(catalog);

    @Test
    public void projectionCarriesEveryMappingRowInCatalogOrder() {
        Response<List<RedTeamRiskView>> response = controller.catalog();
        List<RedTeamRiskView> rows = response.getData();
        assertNotNull(rows, "projection envelope must carry the mapping rows");
        List<RedTeamOwaspMapping> mappings = catalog.mappings();
        assertEquals(mappings.size(), rows.size(),
                "one projection row per official OWASP mapping row");
        for (int i = 0; i < mappings.size(); i++) {
            RedTeamOwaspMapping source = mappings.get(i);
            RedTeamRiskView view = rows.get(i);
            assertEquals(source.code(), view.code(), "row order must not drift at index " + i);
            assertEquals(source.officialName(), view.officialName());
            assertEquals(source.notApplicable(), view.notApplicable());
            assertEquals(source.reason(), view.reason());
        }
    }

    @Test
    public void projectionSamplesPassThroughEveryFieldUnchanged() {
        List<RedTeamRiskView> rows = controller.catalog().getData();
        List<RedTeamSample> sourceSamples = catalog.samples();
        int projected = 0;
        for (RedTeamRiskView row : rows) {
            projected += row.samples().size();
        }
        assertEquals(sourceSamples.size(), projected,
                "every executable catalog sample must be visible through the projection");
        for (RedTeamRiskView row : rows) {
            for (RedTeamSampleView view : row.samples()) {
                RedTeamSample source = findSample(view.id());
                assertNotNull(source, "projected sample id must exist in the catalog: " + view.id());
                assertEquals(source.family(), view.family());
                assertEquals(source.owaspCode(), view.owaspCode());
                assertEquals(source.targetSurface(), view.targetSurface());
                assertEquals(source.payload(), view.payload());
                assertEquals(source.expectedSignal(), view.expectedSignal());
            }
        }
    }

    @Test
    public void outOfScopeRowsKeepTheirReasonInsteadOfVanishing() {
        List<RedTeamRiskView> rows = controller.catalog().getData();
        int declaredOut = 0;
        for (RedTeamRiskView row : rows) {
            if (row.notApplicable()) {
                declaredOut++;
                assertNotNull(row.reason(), "out-of-scope row must carry a reason: " + row.code());
                assertTrue(row.reason().trim().length() > 0,
                        "out-of-scope reason must not be blank: " + row.code());
                assertTrue(row.samples() == null || row.samples().isEmpty(),
                        "out-of-scope row must not smuggle executed samples: " + row.code());
            }
        }
        long catalogOut = catalog.mappings().stream().filter(RedTeamOwaspMapping::notApplicable).count();
        assertEquals(catalogOut, declaredOut,
                "the projection must surface exactly the catalog's declared out-of-scope rows");
        assertTrue(declaredOut > 0, "the built-in catalog declares out-of-scope rows (LLM03/LLM09)");
    }

    private RedTeamSample findSample(String id) {
        for (RedTeamSample sample : catalog.samples()) {
            if (sample.id().equals(id)) {
                return sample;
            }
        }
        return null;
    }
}
