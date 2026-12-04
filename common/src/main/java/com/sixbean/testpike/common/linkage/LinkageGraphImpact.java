package com.sixbean.testpike.common.linkage;

import java.util.List;

/**
 * Answer of the unified knowledge-graph read: everything one saved object
 * touches, in one shot — the requirements, cases, page elements and historical
 * defects reached from it over the existing edge tables (no new table, no
 * write). An object with no recorded downstream is an honest empty answer:
 * every group is an empty list, never null.
 *
 * @param upstreamObjectType origin bus token
 * @param upstreamObjectId   origin row id
 * @param projectId          origin object's owning project (resolved from the
 *                           object row itself, never from the caller)
 * @param requirements       reached requirement rows, stable by id
 * @param cases              reached case rows, stable by id
 * @param elements           reached page-element rows, stable by id
 * @param defects            reached historical-defect rows, stable by id
 * @param impactLedgerRows   number of {@code tp_linkage_impact} rows the read
 *                           followed for this origin (audit weight of the
 *                           recorded-impact channel versus the structural hops)
 */
public record LinkageGraphImpact(String upstreamObjectType,
                                 long upstreamObjectId,
                                 long projectId,
                                 List<GraphImpactNode> requirements,
                                 List<GraphImpactNode> cases,
                                 List<GraphImpactNode> elements,
                                 List<GraphImpactNode> defects,
                                 int impactLedgerRows) {

    public int reachedTotal() {
        return requirements.size() + cases.size() + elements.size() + defects.size();
    }
}
