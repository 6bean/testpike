package com.sixbean.testpike.core.linkage.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.linkage.GraphImpactNode;
import com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import com.sixbean.testpike.common.linkage.LinkageGraphPageView;
import com.sixbean.testpike.core.linkage.domain.service.LinkageGraphQueryService;
import com.sixbean.testpike.core.linkage.domain.service.LinkageImpactQueryService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dialog read-door contract for the paged knowledge-graph endpoint
 * ({@code GET /internal/linkage-impacts/graph/page}). The door is reachable from the
 * pass-through channel, so it must answer only under an explicit project anchor: the
 * owning project resolved by the kernel from the origin row has to equal the claimed
 * projectId, and a mismatch is refused naming both values plus the way to fix it
 * (three-element refusal, never a silent filter or an empty graph). Paging itself
 * reuses the shared page view — the door windows facets and keeps honest totals
 * without re-deriving any ordering or counting rule.
 *
 * <p>The query-service stand-in is L2 isolation of the walk kernel (the kernel's own
 * rules are pinned by LinkageGraphQueryKernelTest against the real database); this
 * class judges only the door's anchor adjudication and windowing.
 */
class LinkageGraphDoorAnchorTest {

    private LinkageGraphImpact impactOwnedBy(long ownerProject, int cases, int requirements) {
        return new LinkageGraphImpact("api_spec", 42L, ownerProject,
                LongStream.rangeClosed(1, requirements).mapToObj(i ->
                        new GraphImpactNode("requirement", i, ownerProject, "req-" + i, "structural")).toList(),
                LongStream.rangeClosed(100, 99L + cases).mapToObj(i ->
                        new GraphImpactNode("case", i, ownerProject, "case-" + i, "impact-ledger")).toList(),
                List.of(), List.of(), 3);
    }

    /** Kernel stub: always answers with one fixed owner-project reach set. */
    private LinkageImpactInternalController doorReturning(LinkageGraphImpact answer) {
        LinkageGraphQueryService kernel = new LinkageGraphQueryService() {
            @Override
            public LinkageGraphImpact queryGraph(String upstreamType, long upstreamId) {
                return answer;
            }

            @Override
            public List<LinkageGraphGroundingRow> groundingRows(long projectId, String question, int budget) {
                return List.of();
            }
        };
        return new LinkageImpactInternalController(null, kernel);
    }

    @Test
    void anchorMatchesOwnerAndFacetsPageWithHonestTotals() {
        LinkageImpactInternalController door = doorReturning(impactOwnedBy(7L, 60, 2));
        Response<LinkageGraphPageView> response = door.graphPage("api_spec", 42L, 7L, 2, 50);
        LinkageGraphPageView page = response.getData();
        assertEquals(7L, page.projectId());
        assertEquals(2, page.page());
        assertEquals(50, page.pageSize());
        assertEquals(2, page.requirementsTotal());
        assertTrue(page.requirements().isEmpty(), "2-row facet has nothing on page 2");
        assertEquals(10, page.cases().size(), "page 2 of 60 rows at size 50");
        assertEquals(60, page.casesTotal());
        assertEquals(3, page.impactLedgerRows());
    }

    @Test
    void anchorMismatchIsRefusedNamingBothValuesAndTheFix() {
        LinkageImpactInternalController door = doorReturning(impactOwnedBy(7L, 1, 1));
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.graphPage("api_spec", 42L, 9L, 1, 50));
        String message = refusal.getMessage();
        assertEquals(BizErrorCode.FORBIDDEN, refusal.getCode());
        assertEquals("linkage.impact.page_project_mismatch", refusal.getMessageKey());
        assertArrayEquals(new Object[]{7L, 9L}, refusal.getParams());
        assertTrue(message.contains("9"), "names the claimed project: " + message);
        assertTrue(message.contains("7"), "names the owning project: " + message);
        assertTrue(message.contains("切换") || message.contains("projectId"),
                "names the way to fix it: " + message);
    }

    @Test
    void oversizedRequestsClampAndPagesBeyondTheEndAnswerEmptyWithTotals() {
        LinkageImpactInternalController door = doorReturning(impactOwnedBy(7L, 5, 1));
        LinkageGraphPageView clamped = door.graphPage("api_spec", 42L, 7L, 1, 10000).getData();
        assertEquals(LinkageGraphPageView.MAX_PAGE_SIZE, clamped.pageSize());
        LinkageGraphPageView beyond = door.graphPage("api_spec", 42L, 7L, 9, 50).getData();
        assertTrue(beyond.cases().isEmpty());
        assertEquals(5, beyond.casesTotal(), "honest total survives an empty page");
    }

    @Test
    void kernelRefusalForUnknownOriginTravelsThroughUnchanged() {
        LinkageGraphQueryService kernel = new LinkageGraphQueryService() {
            @Override
            public LinkageGraphImpact queryGraph(String upstreamType, long upstreamId) {
                throw new ServiceException("未知的对象类型 ghost_kind", BizErrorCode.VALIDATION_ERROR);
            }

            @Override
            public List<LinkageGraphGroundingRow> groundingRows(long projectId, String question, int budget) {
                return List.of();
            }
        };
        LinkageImpactInternalController door = new LinkageImpactInternalController(null, kernel);
        ServiceException thrown = assertThrows(ServiceException.class,
                () -> door.graphPage("ghost_kind", 1L, 7L, 1, 50));
        assertTrue(thrown.getMessage().contains("ghost_kind"));
    }
}
