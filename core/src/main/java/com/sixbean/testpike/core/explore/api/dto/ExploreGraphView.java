package com.sixbean.testpike.core.explore.api.dto;

import java.util.List;

/**
 * Composed goal/fact/finding/anchor graph of one explore session.
 *
 * @param nodes   every node in composition order, goal first
 * @param edges   lineage edges between nodes
 * @param anchorCoverage distinct proven anchors divided by the project asset
 *                        total; 0 when the total is not known yet
 * @param danglingEdges steps whose declared parent step is missing from the
 *                        session; they hang off the goal instead of failing
 */
public record ExploreGraphView(List<Node> nodes, List<Edge> edges,
                               double anchorCoverage, int danglingEdges) {

    /**
     * @param id   stable node id: {@code goal}, {@code step:<seq>} or
     *             {@code anchor:<ref>}
     * @param kind one of goal / fact / finding / anchor
     * @param ref  page url, anchor reference or objective text behind the node
     */
    public record Node(String id, String kind, String ref) {
    }

    /**
     * @param from source node id
     * @param to   target node id
     * @param kind one of spawns / yields / proves
     */
    public record Edge(String from, String to, String kind) {
    }
}
