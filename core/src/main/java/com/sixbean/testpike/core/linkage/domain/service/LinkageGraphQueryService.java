package com.sixbean.testpike.core.linkage.domain.service;

import com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;

import java.util.List;

/**
 * Read side of the test knowledge graph (unified multi-hop query surface).
 * <p>Where {@link LinkageImpactQueryService} answers "what did saving X mark
 * pending" from the impact ledger alone, this service answers the whole
 * downstream picture at once — "which requirements, cases, page elements and
 * historical defects does this object touch" — by walking the existing edge
 * tables in one read: {@code tp_linkage_impact} (recorded instance edges),
 * {@code tp_case_requirement} (case↔requirement), {@code tp_case_step}
 * element anchors plus the {@code {{ELEM:name}}} dialect (case↔page element)
 * and {@code tp_defect.case_id} (case↔historical defect). No new table, no
 * copy of the edge ledger, and the read itself never writes.
 * <p>Ownership follows the impact-ledger rule: the answer is always scoped to
 * the origin object's own project, resolved from the object row itself. A
 * same-named element or a linked case in another project never leaks in.
 */
public interface LinkageGraphQueryService {

    /**
     * Walk the graph from one saved object and return every reached object,
     * grouped by facet.
     *
     * @param upstreamObjectType origin bus token: {@code case},
     *                           {@code requirement}, {@code api_spec},
     *                           {@code web_element} or {@code defect}
     * @param upstreamObjectId   origin row id
     * @return grouped reach set; empty groups when nothing is touched
     * @throws com.sixbean.testpike.common.exception.ServiceException when the
     *         kind is not a graph member or the origin row no longer exists —
     *         refused with the offending value named and the supported entry
     *         points listed, never answered as an empty graph
     */
    LinkageGraphImpact queryGraph(String upstreamObjectType, long upstreamObjectId);

    /**
     * Dialog grounding read: the saved objects whose titles this question
     * literally names inside one project, each answered with a compact fact
     * line of what it touches (the same {@link #queryGraph} kernel, so the
     * hop vocabulary and the ownership rule live exactly once).
     * <p>An origin whose reach is empty emits no row — silence, never an
     * empty fact line. Matching is plain substring containment of the stored
     * title inside the question (no tokenizer, no second ranking authority:
     * whether the material is worth citing stays a grounding-kernel call).
     *
     * @param projectId asking project segment (H1 boundary; foreign titles
     *                  never enter the pool)
     * @param question  the user question for this turn
     * @param budget    maximum origins processed, most specific (longest)
     *                  title first; capped server-side; {@code <= 0} answers
     *                  empty without touching the graph
     * @return material rows, stable by the origin ordering above
     */
    List<LinkageGraphGroundingRow> groundingRows(long projectId, String question, int budget);
}
