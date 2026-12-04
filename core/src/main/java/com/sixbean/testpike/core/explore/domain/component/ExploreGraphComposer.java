package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.core.explore.api.dto.ExploreGraphView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Composes the goal/fact/finding/anchor graph of one explore session from the
 * lineage columns of {@code tp_explore_step}. Pure function over already-read
 * rows: no database access, no state, so the same composition serves the
 * session detail read door and the lineage view of the follow-up batch.
 * <p>The goal node is the session objective; findings and anchors stay in
 * their own ledgers (anomaly ledger, page-element ledger) and surface here
 * only as graph nodes, which is why this segment adds an edge instead of a new
 * table or a second state machine.
 */
public final class ExploreGraphComposer {

    public static final String NODE_GOAL = "goal";
    public static final String NODE_FACT = "fact";
    public static final String NODE_FINDING = "finding";
    public static final String NODE_ANCHOR = "anchor";

    public static final String EDGE_SPAWNS = "spawns";
    public static final String EDGE_YIELDS = "yields";
    public static final String EDGE_PROVES = "proves";

    public static final Set<String> NODE_KINDS = Set.of(NODE_GOAL, NODE_FACT, NODE_FINDING, NODE_ANCHOR);
    public static final Set<String> EDGE_KINDS = Set.of(EDGE_SPAWNS, EDGE_YIELDS, EDGE_PROVES);

    private static final String STEP_PREFIX = "step:";
    private static final String ANCHOR_PREFIX = "anchor:";

    private ExploreGraphComposer() {
    }

    /**
 * One lineage row as read from a step: the node kind it records, the
 * declared parent and the anchor reference it carries (all nullable on
 * steps written before the lineage segment).
 */
    public record Lineage(int seq, String nodeKind, String edgeKind, Integer parentSeq, String anchorRef) {
    }

    public static ExploreGraphView compose(String goalText, List<Lineage> steps, int assetTotal) {
        List<ExploreGraphView.Node> nodes = new ArrayList<>();
        List<ExploreGraphView.Edge> edges = new ArrayList<>();
        nodes.add(new ExploreGraphView.Node(NODE_GOAL, NODE_GOAL, goalText == null ? "" : goalText));

        List<Lineage> ordered = steps == null ? List.of() : steps;
        Set<Integer> seqs = new LinkedHashSet<>();
        for (Lineage step : ordered) {
            seqs.add(step.seq());
        }

        Set<String> anchors = new LinkedHashSet<>();
        Map<String, Boolean> anchorNodeAdded = new LinkedHashMap<>();
        int dangling = 0;
        for (Lineage step : ordered) {
            String kind = step.nodeKind();
            if (kind == null || !NODE_KINDS.contains(kind)) {
                kind = NODE_FACT;
            }
            String nodeId = STEP_PREFIX + step.seq();
            nodes.add(new ExploreGraphView.Node(nodeId, kind, step.anchorRef()));

            String from = NODE_GOAL;
            if (step.parentSeq() != null) {
                if (seqs.contains(step.parentSeq()) && step.parentSeq() < step.seq()) {
                    from = STEP_PREFIX + step.parentSeq();
                } else {
                    dangling++;
                }
            }
            edges.add(new ExploreGraphView.Edge(from, nodeId, edgeKindOf(step, kind)));

            String anchorRef = step.anchorRef();
            boolean proves = NODE_ANCHOR.equals(kind) || EDGE_PROVES.equals(edgeKindOf(step, kind));
            // only a proven anchor counts towards coverage: a fact row may carry
            // the page it visited, which is a location rather than an asset.
            if (proves && anchorRef != null && !anchorRef.isBlank()) {
                anchors.add(anchorRef);
                String anchorId = ANCHOR_PREFIX + anchorRef;
                if (anchorNodeAdded.putIfAbsent(anchorId, Boolean.TRUE) == null) {
                    nodes.add(new ExploreGraphView.Node(anchorId, NODE_ANCHOR, anchorRef));
                    edges.add(new ExploreGraphView.Edge(nodeId, anchorId, EDGE_PROVES));
                }
            }
        }
        double coverage = assetTotal <= 0 ? 0.0 : (double) anchors.size() / assetTotal;
        return new ExploreGraphView(nodes, edges, coverage, dangling);
    }

    private static String edgeKindOf(Lineage step, String nodeKind) {
        String declared = step.edgeKind();
        if (declared != null && EDGE_KINDS.contains(declared)) {
            return declared;
        }
        if (NODE_FINDING.equals(nodeKind)) {
            return EDGE_YIELDS;
        }
        if (NODE_ANCHOR.equals(nodeKind)) {
            return EDGE_PROVES;
        }
        return EDGE_SPAWNS;
    }
}
