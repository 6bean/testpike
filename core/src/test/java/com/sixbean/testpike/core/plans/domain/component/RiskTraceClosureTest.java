package com.sixbean.testpike.core.plans.domain.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * L2 contract for the traceability closure walk: from a set of changed objects
 * the selector must reach every case that the linkage ledger and the coverage
 * matrix connect to the change, at its shortest hop distance, within the hop
 * budget, and never loop on cyclic edges.
 *
 * The SQL read side of {@link RiskTraceClosure} is exercised by the live
 * trigger-window suite once the CI/API entry exists; this class pins the graph
 * semantics the read side feeds into.
 */
class RiskTraceClosureTest {

    private static Map<Long, Integer> expand(int maxHops, Map<String, List<TraceObjectRef>> adjacency,
            Map<Long, List<Long>> requirementCases, TraceObjectRef... seeds) {
        Function<TraceObjectRef, List<TraceObjectRef>> edges =
                ref -> adjacency.getOrDefault(ref.key(), List.of());
        Function<Long, List<Long>> casesOf =
                id -> requirementCases.getOrDefault(id, List.of());
        return RiskTraceClosure.expand(Arrays.asList(seeds), maxHops, edges, casesOf);
    }

    @Test
    void directlyImpactedCaseIsHopOne() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("api_spec#7", List.of(new TraceObjectRef("case", 101L)));
        Map<Long, Integer> result = expand(3, adjacency, Map.of(), new TraceObjectRef("api_spec", 7L));
        assertEquals(Map.of(101L, 1), result);
    }

    @Test
    void requirementSeedReachesCoveringCasesAtHopOne() {
        Map<Long, List<Long>> casesOf = new LinkedHashMap<>();
        casesOf.put(21L, List.of(201L, 202L));
        Map<Long, Integer> result = expand(3, new HashMap<>(), casesOf, new TraceObjectRef("requirement", 21L));
        assertEquals(1, result.get(201L));
        assertEquals(1, result.get(202L));
    }

    @Test
    void requirementReachedViaImpactAddsOneMoreHop() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("api_spec#7", List.of(new TraceObjectRef("requirement", 21L)));
        Map<Long, Integer> result = expand(3, adjacency, Map.of(21L, List.of(201L)),
                new TraceObjectRef("api_spec", 7L));
        assertEquals(Map.of(201L, 2), result);
    }

    @Test
    void seedCaseItselfIsKeptAtHopOne() {
        Map<Long, Integer> result = expand(3, new HashMap<>(), Map.of(), new TraceObjectRef("case", 301L));
        assertEquals(Map.of(301L, 1), result);
    }

    @Test
    void shortestPathWinsWhenTwoRoutesReachTheSameCase() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("api_spec#7", List.of(
                new TraceObjectRef("case", 101L),
                new TraceObjectRef("requirement", 21L)));
        adjacency.put("requirement#21", List.of(new TraceObjectRef("case", 101L)));
        Map<Long, Integer> result = expand(3, adjacency, Map.of(21L, List.of(101L)),
                new TraceObjectRef("api_spec", 7L));
        assertEquals(Map.of(101L, 1), result);
    }

    @Test
    void hopBudgetStopsDeeperReaches() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("api_spec#7", List.of(new TraceObjectRef("page_element", 55L)));
        adjacency.put("page_element#55", List.of(new TraceObjectRef("case", 101L)));
        Map<Long, Integer> within = expand(3, adjacency, Map.of(), new TraceObjectRef("api_spec", 7L));
        assertEquals(Map.of(101L, 2), within);
        Map<Long, Integer> beyond = expand(1, adjacency, Map.of(), new TraceObjectRef("api_spec", 7L));
        assertTrue(beyond.isEmpty(), "a two-hop case must not leak into a one-hop budget");
    }

    @Test
    void cyclicEdgesTerminateAndCaseRequirementCoverageIsNotWalkedBackwards() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("requirement#21", List.of(new TraceObjectRef("api_spec", 7L)));
        adjacency.put("api_spec#7", List.of(new TraceObjectRef("requirement", 21L)));
        Map<Long, Integer> result = expand(6, adjacency, Map.of(21L, List.of(201L)),
                new TraceObjectRef("requirement", 21L));
        assertEquals(Map.of(201L, 1), result);
    }

    @Test
    void emptyOrNullSeedListYieldsEmptyClosure() {
        Map<Long, Integer> fromNull = RiskTraceClosure.expand(null, 3, ref -> List.of(), id -> List.of());
        assertTrue(fromNull.isEmpty());
        Map<Long, Integer> fromEmpty = RiskTraceClosure.expand(new ArrayList<>(), 3,
                ref -> List.of(), id -> List.of());
        assertTrue(fromEmpty.isEmpty());
    }

    @Test
    void maxHopsBelowOneIsClampedUpward() {
        Map<String, List<TraceObjectRef>> adjacency = new HashMap<>();
        adjacency.put("api_spec#7", List.of(new TraceObjectRef("case", 101L)));
        Map<Long, Integer> result = expand(0, adjacency, Map.of(), new TraceObjectRef("api_spec", 7L));
        assertEquals(Map.of(101L, 1), result, "budget below one must clamp to one, never to zero");
    }
}
