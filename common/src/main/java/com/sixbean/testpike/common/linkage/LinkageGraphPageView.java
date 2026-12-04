package com.sixbean.testpike.common.linkage;

import java.util.List;

/**
 * Paged projection of one unified-graph answer (S-group contract: a list
 * door pages instead of dumping the full reach set). Each facet group —
 * requirements, cases, elements, defects — is sliced with the same
 * page/pageSize window while its honest total travels alongside, so the
 * screen can show "N reached, page X" per group without a second call.
 * The segment is pure presentation: no ordering, grouping or counting rule
 * is re-derived here — the reach set arrives whole from the graph read
 * core and stays stable by id, and this record only windows it.
 *
 * @param upstreamObjectType origin bus token
 * @param upstreamObjectId origin row id
 * @param projectId owning project resolved by core from the origin
 * row (never from the caller)
 * @param page 1-based page window actually served
 * @param pageSize facet group size cap applied to every facet
 * @param requirements this page of reached requirement rows
 * @param cases this page of reached case rows
 * @param elements this page of reached page-element rows
 * @param defects this page of reached historical-defect rows
 * @param requirementsTotal full requirement count before the segment
 * @param casesTotal full case count before the segment
 * @param elementsTotal full element count before the segment
 * @param defectsTotal full defect count before the segment
 * @param impactLedgerRows {@code tp_linkage_impact} rows the read followed
 * for this origin (audit weight of the recorded
 * edge channel versus the structural hops)
 */
public record LinkageGraphPageView(String upstreamObjectType,
                                   long upstreamObjectId,
                                   long projectId,
                                   int page,
                                   int pageSize,
                                   List<GraphImpactNode> requirements,
                                   List<GraphImpactNode> cases,
                                   List<GraphImpactNode> elements,
                                   List<GraphImpactNode> defects,
                                   int requirementsTotal,
                                   int casesTotal,
                                   int elementsTotal,
                                   int defectsTotal,
                                   int impactLedgerRows) {

    /** Upper bound for one facet page; larger requests clamp to it. */
    public static final int MAX_PAGE_SIZE = 200;

    /** Default facet page size shipped to consumers that pass none. */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** Full (pre-slice) count of everything the walk reached. */
    public int reachedTotal() {
        return requirementsTotal + casesTotal + elementsTotal + defectsTotal;
    }

    /**
     * Window one full graph answer into a page. Page and size clamp to
     * {@code [1, MAX_PAGE_SIZE]} instead of rejecting — an oversized request
     * answers with the widest legal window, and a page beyond the end
     * answers empty with honest totals.
     */
    public static LinkageGraphPageView of(LinkageGraphImpact impact, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageSize));
        return new LinkageGraphPageView(
                impact.upstreamObjectType(),
                impact.upstreamObjectId(),
                impact.projectId(),
                safePage,
                safeSize,
                slice(impact.requirements(), safePage, safeSize),
                slice(impact.cases(), safePage, safeSize),
                slice(impact.elements(), safePage, safeSize),
                slice(impact.defects(), safePage, safeSize),
                impact.requirements().size(),
                impact.cases().size(),
                impact.elements().size(),
                impact.defects().size(),
                impact.impactLedgerRows());
    }

    private static List<GraphImpactNode> slice(List<GraphImpactNode> rows, int page, int size) {
        int from = (page - 1) * size;
        if (from >= rows.size()) {
            return List.of();
        }
        return List.copyOf(rows.subList(from, Math.min(from + size, rows.size())));
    }
}
