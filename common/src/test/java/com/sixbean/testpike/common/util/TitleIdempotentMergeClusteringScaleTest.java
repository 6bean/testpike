package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scale and membership guarantees of the near-duplicate clustering that backs
 * the whole-generation preview faces.
 * <p>
 * The index used to prune candidate cluster heads must never change which rows
 * end up together, and a generation of a thousand rows must stay inside a
 * bounded time budget: a preview that recomputes the cut quadratically on
 * every request runs past the internal read timeout and answers the reviewer
 * with "downstream unreachable".
 */
class TitleIdempotentMergeClusteringScaleTest {

    private record Row(String title, String criteria) {
    }

    private static List<List<Integer>> indexes(List<List<Row>> clusters, List<Row> rows) {
        boolean[] used = new boolean[rows.size()];
        List<List<Integer>> result = new ArrayList<>();
        for (List<Row> cluster : clusters) {
            List<Integer> members = new ArrayList<>();
            for (Row member : cluster) {
                for (int i = 0; i < rows.size(); i++) {
                    if (!used[i] && rows.get(i).equals(member)) {
                        used[i] = true;
                        members.add(i);
                        break;
                    }
                }
            }
            result.add(members);
        }
        return result;
    }

    /**
     * Exact repeats pair up, the unrelated row and the row without any text
     * stay alone, and both the cluster order and the representative (first
     * row) stay those of input order.
     */
    @Test
    void indexedClusteringKeepsExactMembership() {
        List<Row> rows = List.of(
                new Row("order duplicate creates one order", "only one order is created"),
                new Row("order duplicate creates one order", "only one order is created"),
                new Row("invoice rejection needs a reason", "the reviewer must type a reason"),
                new Row("", ""),
                new Row("order duplicate creates one order", "only one order is created"));

        List<List<Integer>> clusters = indexes(
                TitleIdempotentMerge.clusterNearDuplicates(rows, Row::title, Row::criteria, 0.90),
                rows);

        assertEquals(List.of(List.of(0, 1, 4), List.of(2), List.of(3)), clusters,
                "repeats of the same rule share a cluster, unrelated and textless rows stay alone");
    }

    /**
     * A thousand realistic rows must finish well inside the preview budget,
     * every cluster member must actually reach the threshold against its own
     * representative, and the input order must survive.
     */
    @Test
    void thousandRowGenerationStaysInsideBudget() {
        long budgetMillis = Long.getLong("preview.cluster.budget.millis", 5000L);
        Random random = new Random(20261203L);
        List<String> verbs = List.of("submit", "approve", "reject", "archive", "restore", "audit");
        List<String> nouns = List.of("order", "invoice", "shipment", "customer", "contract", "ticket");
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            String verb = verbs.get(random.nextInt(verbs.size()));
            String noun = nouns.get(random.nextInt(nouns.size()));
            rows.add(new Row(verb + " " + noun + " dataset " + i + " keeps its own identity",
                    "the " + noun + " keeps identifier " + i + " and the operator sees the outcome"));
        }

        long started = System.nanoTime();
        List<List<Row>> clusters = TitleIdempotentMerge.clusterNearDuplicates(
                rows, Row::title, Row::criteria, 0.90);
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        System.out.printf("[CLUSTER] rows=%d clusters=%d elapsed=%dms budget=%dms%n",
                rows.size(), clusters.size(), elapsedMillis, budgetMillis);
        assertTrue(elapsedMillis <= budgetMillis,
                "clustering 1000 rows took " + elapsedMillis + "ms, budget " + budgetMillis + "ms");

        for (List<Row> cluster : clusters) {
            Row head = cluster.get(0);
            for (Row member : cluster) {
                assertTrue(TitleIdempotentMerge.sameRuleScore(
                                head.title(), head.criteria(), member.title(), member.criteria()) >= 0.90,
                        "every member must reach the threshold against its representative");
            }
        }
        List<Row> flattened = clusters.stream().flatMap(List::stream).toList();
        assertEquals(rows.size(), flattened.size(), "clustering never drops or duplicates a row");
        assertTrue(flattened.containsAll(rows), "every input row stays in exactly one cluster");
    }
}
