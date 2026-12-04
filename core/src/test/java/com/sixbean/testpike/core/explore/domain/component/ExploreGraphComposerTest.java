package com.sixbean.testpike.core.explore.domain.component;

import com.sixbean.testpike.core.explore.api.dto.ExploreGraphView;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Graph composition contract of the explore lineage segment: the node and edge
 * vocabularies match the lineage migration, the goal node is always the root,
 * a missing parent never breaks composition, and anchor coverage never divides
 * by a zero asset total.
 */
class ExploreGraphComposerTest {

    private static Path repoFile(String relative) {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve(relative);
            if (Files.exists(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("repository file not found from user.dir: " + relative);
    }

    @Test
    void vocabulariesMatchTheLineageMigration() throws Exception {
        String ddl = Files.readString(repoFile("db/migration/V775__explore_step_graph_lineage.sql"));
        Set<String> nodeChecks = quotedValues(ddl, "ck_explore_step_node_kind");
        Set<String> edgeChecks = quotedValues(ddl, "ck_explore_step_edge_kind");
        assertEquals(Set.of("goal", "fact", "finding", "anchor"), nodeChecks);
        assertEquals(Set.of("spawns", "yields", "proves"), edgeChecks);
        assertEquals(nodeChecks, ExploreGraphComposer.NODE_KINDS);
        assertEquals(edgeChecks, ExploreGraphComposer.EDGE_KINDS);
        for (String column : List.of("node_kind", "edge_kind", "parent_seq", "anchor_ref")) {
            assertTrue(ddl.contains("ADD COLUMN IF NOT EXISTS " + column), column + " column missing");
        }
        assertFalse(ddl.contains("CREATE TABLE"), "the slice adds an edge, never a second table");
    }

    private static Set<String> quotedValues(String ddl, String constraint) {
        int at = ddl.indexOf(constraint);
        if (at < 0) {
            return Set.of();
        }
        String window = ddl.substring(at, Math.min(ddl.length(), at + 400));
        int in = window.indexOf("IN (");
        int end = window.indexOf(")", in);
        return java.util.Arrays.stream(window.substring(in + 4, end).split(","))
                .map(String::trim)
                .map(token -> token.replace("'", ""))
                .collect(Collectors.toSet());
    }

    @Test
    void chainsFactsFindingsAndAnchorsUnderTheGoal() {
        List<ExploreGraphComposer.Lineage> steps = List.of(
                new ExploreGraphComposer.Lineage(1, "fact", "spawns", null, "https://shop.local/cart"),
                new ExploreGraphComposer.Lineage(2, "fact", "spawns", 1, "https://shop.local/cart"),
                new ExploreGraphComposer.Lineage(3, "finding", "yields", 2, "https://shop.local/cart"),
                new ExploreGraphComposer.Lineage(4, "fact", "proves", 3, "/cart#total"));

        ExploreGraphView graph = ExploreGraphComposer.compose("checkout flow", steps, 4);

        List<String> ids = graph.nodes().stream().map(ExploreGraphView.Node::id).toList();
        assertEquals("goal", ids.get(0));
        assertTrue(ids.containsAll(List.of("step:1", "step:2", "step:3", "step:4", "anchor:/cart#total")));
        assertEquals("goal", graph.edges().stream()
                .filter(e -> e.to().equals("step:1")).findFirst().orElseThrow().from());
        assertEquals("step:1", graph.edges().stream()
                .filter(e -> e.to().equals("step:2")).findFirst().orElseThrow().from());
        assertEquals("yields", graph.edges().stream()
                .filter(e -> e.to().equals("step:3")).findFirst().orElseThrow().kind());
        assertEquals("proves", graph.edges().stream()
                .filter(e -> e.to().equals("anchor:/cart#total")).findFirst().orElseThrow().kind());
        assertEquals(0, graph.danglingEdges());
        assertEquals(1.0 / 4, graph.anchorCoverage(), 0.0001);
    }

    @Test
    void missingParentHangsOffTheGoalInsteadOfBreakingComposition() {
        List<ExploreGraphComposer.Lineage> steps = List.of(
                new ExploreGraphComposer.Lineage(1, "fact", null, null, null),
                new ExploreGraphComposer.Lineage(2, "fact", null, 9, null));

        ExploreGraphView graph = ExploreGraphComposer.compose("survey", steps, 0);

        assertEquals(1, graph.danglingEdges());
        assertEquals("goal", graph.edges().stream()
                .filter(e -> e.to().equals("step:2")).findFirst().orElseThrow().from());
        assertEquals("spawns", graph.edges().stream()
                .filter(e -> e.to().equals("step:2")).findFirst().orElseThrow().kind());
        assertEquals(0.0, graph.anchorCoverage(), 0.0001);
    }

    @Test
    void stepsWrittenBeforeTheSliceDefaultToFacts() {
        List<ExploreGraphComposer.Lineage> steps = List.of(
                new ExploreGraphComposer.Lineage(1, null, null, null, "/products"));

        ExploreGraphView graph = ExploreGraphComposer.compose(null, steps, 2);

        assertEquals("fact", graph.nodes().stream()
                .filter(n -> n.id().equals("step:1")).findFirst().orElseThrow().kind());
        assertEquals(0, graph.danglingEdges());
        assertEquals("", graph.nodes().get(0).ref());
    }

    @Test
    void emptySessionYieldsOnlyTheGoalNode() {
        ExploreGraphView graph = ExploreGraphComposer.compose("nothing yet", List.of(), 0);

        assertEquals(1, graph.nodes().size());
        assertEquals(0, graph.edges().size());
        assertEquals(0.0, graph.anchorCoverage(), 0.0001);
    }
}
