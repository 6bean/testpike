package com.sixbean.testpike.admin.linkage.api.controller;

import com.sixbean.testpike.admin.linkage.infrastructure.remote.client.CoreLinkageImpactClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.linkage.GraphImpactNode;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import com.sixbean.testpike.common.linkage.LinkageGraphPageView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unified-graph read bridge contract. Posture mirrors the pending-impact
 * bridge precedent: the owning project is resolved by core from the origin
 * object row itself; the caller's projectId only names the viewer segment —
 * a foreign coordinate rejects the whole call (the answer is never silently
 * filtered at the bridge). Facets page per group with honest totals so a
 * wide reach set stays bounded on screen (S-group). The client stand-in is
 * L2 bridge isolation only (same precedent family); the real admin-to-core
 * hop is exercised by the L3 seam window.
 */
class LinkageGraphImpactBridgeTest {

    private final CoreLinkageImpactClient client = mock(CoreLinkageImpactClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final LinkageGraphImpactController controller =
            new LinkageGraphImpactController(client, guard);

    private GraphImpactNode node(String kind, long id) {
        return new GraphImpactNode(kind, id, 7L, kind + "-" + id, "impact-ledger");
    }

    private LinkageGraphImpact impact(int cases, int requirements, int elements, int defects) {
        return new LinkageGraphImpact("api_spec", 42L, 7L,
                LongStream.rangeClosed(1, requirements).mapToObj(i -> node("requirement", i)).toList(),
                LongStream.rangeClosed(100, 99L + cases).mapToObj(i -> node("case", i)).toList(),
                LongStream.rangeClosed(200, 199L + elements).mapToObj(i -> node("web_element", i)).toList(),
                LongStream.rangeClosed(300, 299L + defects).mapToObj(i -> node("defect", i)).toList(),
                5);
    }

    @Test
    void graphQuery_pagesEachFacet_andGatesOnCoreResolvedOwner() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(3, 2, 1, 0));

        LinkageGraphPageView view = controller.graph("api_spec", 42L, 7L, 1, 2).getData();

        assertEquals(7L, view.projectId());
        assertEquals(2, view.cases().size(), "pageSize caps each facet group");
        assertEquals(3, view.casesTotal(), "honest total survives the slice");
        assertEquals(2, view.requirements().size());
        assertEquals(1, view.elements().size(), "facet smaller than pageSize returns whole");
        assertEquals(0, view.defects().size());
        assertEquals(6, view.reachedTotal(), "total counts the full reach set, not the page");
        verify(guard).assertCanView(any(), eq(7L));
    }

    @Test
    void secondPage_continuesEachFacetCursor() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(3, 0, 0, 0));

        LinkageGraphPageView view = controller.graph("api_spec", 42L, 7L, 2, 2).getData();

        assertEquals(1, view.cases().size(), "page 2 of 3 rows at size 2 yields the tail");
        assertEquals(102L, view.cases().get(0).objectId(), "stable by-id order across pages");
    }

    @Test
    void oversizedPageSize_clampsToBound_neverErrors() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(3, 0, 0, 0));

        LinkageGraphPageView view = controller.graph("api_spec", 42L, 7L, 1, 10_000).getData();

        assertEquals(LinkageGraphPageView.MAX_PAGE_SIZE, view.pageSize(),
                "pageSize clamps to the shipped bound");
    }

    @Test
    void foreignSlice_rejectsTheWholeCall_neverRevealsForeignNodes() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(1, 1, 0, 0));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.graph("api_spec", 42L, 8L, 1, 50));
        assertEquals(BizErrorCode.FORBIDDEN, refused.getCode());
    }

    @Test
    void missingSlice_withReachedRows_rejectsAskingForTheProjectContext() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(1, 0, 0, 0));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.graph("api_spec", 42L, null, 1, 50));
        assertTrue(refused.getMessage() != null && !refused.getMessage().isBlank(),
                "the refusal names what the user must do, in operating language");
    }

    @Test
    void emptyReach_withNoSlice_staysZeroDisturbance() {
        when(client.graph("api_spec", 42L)).thenReturn(impact(0, 0, 0, 0));

        LinkageGraphPageView view = controller.graph("api_spec", 42L, null, 1, 50).getData();

        assertEquals(0, view.reachedTotal());
        verify(guard, never()).assertCanView(any(), any(Long.class));
    }

    @Test
    void kernelRefusal_passesThroughVerbatim_neverRewrittenAtBridge() {
        when(client.graph("banana", 1L))
                .thenThrow(new ServiceException("banana 不是图谱成员", BizErrorCode.VALIDATION_ERROR));

        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.graph("banana", 1L, 7L, 1, 50));
        assertTrue(refused.getMessage().contains("banana"),
                "the origin refusal keeps its named value across the hop");
    }
}
