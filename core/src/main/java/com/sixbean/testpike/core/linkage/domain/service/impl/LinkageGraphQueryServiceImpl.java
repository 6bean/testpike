package com.sixbean.testpike.core.linkage.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.linkage.domain.component.LinkageRefusals;
import com.sixbean.testpike.core.cases.domain.component.CaseStepAnchorNormalizer;
import com.sixbean.testpike.common.linkage.GraphImpactNode;
import com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import com.sixbean.testpike.core.linkage.api.dto.UpstreamOwnership;
import com.sixbean.testpike.core.linkage.domain.component.LinkageUpstreamOwnership;
import com.sixbean.testpike.core.linkage.domain.service.LinkageGraphQueryService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Multi-hop read kernel of the test knowledge graph.
 * <p>Every edge walked here already exists: the recorded-impact ledger, the
 * case↔requirement links, the case-step element anchors (single dialect source
 * {@link CaseStepAnchorNormalizer}) and the defect→case anchor. The kernel
 * only joins them, never writes — the zero-write property over the five edge
 * tables is a contract asserted by the kernel test.
 * <p>Ownership of case/requirement origins resolves through the existing
 * single source {@link LinkageUpstreamOwnership}; the three further graph
 * members carry their project column directly and are read from their own row
 * (the shared component is deliberately untouched so its notification consumers
 * keep their old vocabulary).
 */
@Service
public class LinkageGraphQueryServiceImpl implements LinkageGraphQueryService {

    /** Graph members the kernel can start from (closed vocabulary). */
    private static final Set<String> SUPPORTED_KINDS =
            Set.of("case", "requirement", "api_spec", "web_element", "defect");

    /** Candidate step rows: anchored or dialect-carrying, inside one project. */
    private static final String SELECT_STEP_REFS = """
            SELECT s.case_id AS cid, s.anchor::text AS anchor_text, s.description AS descr
            FROM tp_case_step s
            JOIN tp_test_case tc ON tc.id = s.case_id
            WHERE tc.project_id = :pid AND tc.deleted = 0
              AND (s.anchor IS NOT NULL OR s.description LIKE '%{{ELEM:%')
            """;

    /**
     * Question-named origins inside one project: the stored title/name of a
     * graph member appearing literally in the question text (strpos keeps the
     * match a plain substring test — no LIKE wildcard semantics). Longest
     * (most specific) title first, so a tight name wins the budget over a
     * generic one.
     */
    private static final String SELECT_GROUNDING_ORIGINS = """
            SELECT origin_type, origin_id, origin_label FROM (
                SELECT 'requirement' AS origin_type, id AS origin_id, title AS origin_label
                  FROM tp_requirement
                 WHERE project_id = :pid AND deleted = 0
                   AND title <> '' AND strpos(:q, title) > 0
                UNION ALL
                SELECT 'case', id, title
                  FROM tp_test_case
                 WHERE project_id = :pid AND deleted = 0
                   AND title <> '' AND strpos(:q, title) > 0
                UNION ALL
                SELECT 'api_spec', id, name
                  FROM tp_api_spec
                 WHERE project_id = :pid
                   AND name <> '' AND strpos(:q, name) > 0
                UNION ALL
                SELECT 'web_element', id, name
                  FROM tp_web_element
                 WHERE project_id = :pid
                   AND name <> '' AND strpos(:q, name) > 0
            ) matched
            ORDER BY length(origin_label) DESC, origin_type ASC, origin_id ASC
            LIMIT :budget
            """;

    /** Origins a single grounding read may process (hot-free guard rail). */
    private static final int GROUNDING_BUDGET_CAP = 20;

    /** Reached labels listed per facet before the count suffix takes over. */
    private static final int FACT_FACET_CAP = 8;

    private final NamedParameterJdbcTemplate named;
    private final LinkageUpstreamOwnership ownership;
    private final CaseStepAnchorNormalizer anchorNormalizer;
    private final ObjectMapper objectMapper;

    public LinkageGraphQueryServiceImpl(NamedParameterJdbcTemplate named,
                                        LinkageUpstreamOwnership ownership,
                                        CaseStepAnchorNormalizer anchorNormalizer,
                                        ObjectMapper objectMapper) {
        this.named = named;
        this.ownership = ownership;
        this.anchorNormalizer = anchorNormalizer;
        this.objectMapper = objectMapper;
    }

    @Override
    public LinkageGraphImpact queryGraph(String upstreamObjectType, long upstreamObjectId) {
        String kind = upstreamObjectType == null ? "" : upstreamObjectType.trim();
        if (!SUPPORTED_KINDS.contains(kind)) {
            throw LinkageRefusals.graphKindUnsupported(kind);
        }
        GraphQueryOrigin origin = resolveOrigin(kind, upstreamObjectId);

        Map<Long, String> casePaths = new LinkedHashMap<>();
        Map<Long, String> requirementPaths = new LinkedHashMap<>();
        Map<Long, String> elementPaths = new LinkedHashMap<>();
        Map<Long, String> defectPaths = new LinkedHashMap<>();

        seedOrigin(kind, origin, casePaths, requirementPaths, elementPaths, defectPaths);
        int ledgerRows = followImpactLedger(kind, upstreamObjectId, casePaths, requirementPaths);

        // Structural hop: the cases reached above carry the rest of the picture.
        Map<Long, Set<String>> stepRefs = collectStepRefs(origin.projectId());
        if (!casePaths.isEmpty()) {
            addRequirementsOfCases(origin.projectId(), casePaths.keySet(), requirementPaths);
            addDefectsOfCases(origin.projectId(), casePaths.keySet(), defectPaths);
            addElementsOfCases(origin.projectId(), casePaths.keySet(), stepRefs, elementPaths);
        }

        return new LinkageGraphImpact(kind, upstreamObjectId, origin.projectId(),
                labelRequirements(origin.projectId(), requirementPaths),
                labelCases(origin.projectId(), casePaths),
                labelElements(origin.projectId(), elementPaths),
                labelDefects(origin.projectId(), defectPaths),
                ledgerRows);
    }

    @Override
    public List<LinkageGraphGroundingRow> groundingRows(long projectId, String question, int budget) {
        if (question == null || question.isBlank() || budget <= 0) {
            return List.of();
        }
        List<Map<String, Object>> origins = named.queryForList(SELECT_GROUNDING_ORIGINS,
                new MapSqlParameterSource()
                        .addValue("pid", projectId)
                        .addValue("q", question)
                        .addValue("budget", Math.min(budget, GROUNDING_BUDGET_CAP)));
        List<LinkageGraphGroundingRow> rows = new ArrayList<>();
        for (Map<String, Object> origin : origins) {
            String type = String.valueOf(origin.get("origin_type"));
            long id = ((Number) origin.get("origin_id")).longValue();
            String label = String.valueOf(origin.get("origin_label"));
            LinkageGraphImpact reach = queryGraph(type, id);
            String fact = factLine(reach, type, id);
            if (!fact.isEmpty()) {
                rows.add(new LinkageGraphGroundingRow(type, id, reach.projectId(), label, fact));
            }
        }
        return rows;
    }

    /**
     * Compact fact line of one origin's reach: facet name + reached labels,
     * capped per facet so one material row stays bounded. The origin row
     * itself never repeats inside its own line; an origin whose only reach is
     * itself returns the empty string (no material).
     */
    private static String factLine(LinkageGraphImpact reach, String originType, long originId) {
        StringBuilder line = new StringBuilder();
        appendFacet(line, "波及需求", reach.requirements(), originType, originId);
        appendFacet(line, "波及用例", reach.cases(), originType, originId);
        appendFacet(line, "波及元素", reach.elements(), originType, originId);
        appendFacet(line, "历史缺陷", reach.defects(), originType, originId);
        return line.toString();
    }

    private static void appendFacet(StringBuilder line, String name,
                                    List<GraphImpactNode> nodes,
                                    String originType, long originId) {
        List<String> labels = nodes.stream()
                .filter(n -> !(n.objectType().equals(originType) && n.objectId() == originId))
                .map(GraphImpactNode::label)
                .toList();
        if (labels.isEmpty()) {
            return;
        }
        if (line.length() > 0) {
            line.append('；');
        }
        line.append(name).append('：');
        line.append(String.join("、", labels.subList(0, Math.min(labels.size(), FACT_FACET_CAP))));
        if (labels.size() > FACT_FACET_CAP) {
            line.append("等共").append(labels.size()).append("项");
        }
    }

    /** Origin facts read from the object row itself — caller ids are never trusted. */
    private GraphQueryOrigin resolveOrigin(String kind, long id) {
        Optional<UpstreamOwnership> known = ownership.resolve(kind, id);
        if (known.isPresent()) {
            return new GraphQueryOrigin(known.get().projectId(), null, id);
        }
        if ("api_spec".equals(kind) || "web_element".equals(kind)) {
            String table = "api_spec".equals(kind) ? "tp_api_spec" : "tp_web_element";
            List<Map<String, Object>> rows = named.queryForList(
                    "SELECT project_id FROM " + table + " WHERE id = :id",
                    new MapSqlParameterSource("id", id));
            if (!rows.isEmpty()) {
                return new GraphQueryOrigin(((Number) rows.get(0).get("project_id")).longValue(), null, id);
            }
        }
        if ("defect".equals(kind)) {
            List<Map<String, Object>> rows = named.queryForList(
                    "SELECT project_id, case_id FROM tp_defect WHERE id = :id",
                    new MapSqlParameterSource("id", id));
            if (!rows.isEmpty()) {
                Number caseId = (Number) rows.get(0).get("case_id");
                return new GraphQueryOrigin(((Number) rows.get(0).get("project_id")).longValue(),
                        caseId == null ? null : caseId.longValue(), id);
            }
        }
        if ("case".equals(kind) || "requirement".equals(kind)) {
            // Known kind but the row is gone (deleted upstream): same refusal,
            // named by id so the panel never renders a phantom graph.
            throw LinkageRefusals.graphStartMissingCase(kind, id);
        }
        throw LinkageRefusals.graphStartMissingOther(kind, id);
    }

    private void seedOrigin(String kind, GraphQueryOrigin origin,
                            Map<Long, String> casePaths,
                            Map<Long, String> requirementPaths,
                            Map<Long, String> elementPaths,
                            Map<Long, String> defectPaths) {
        switch (kind) {
            case "case" -> casePaths.putIfAbsent(origin.objectId(), "origin");
            case "requirement" -> {
                requirementPaths.putIfAbsent(origin.objectId(), "origin");
                List<Long> linked = named.queryForList("""
                        SELECT tc.id FROM tp_case_requirement cr
                        JOIN tp_test_case tc ON tc.id = cr.case_id
                        WHERE cr.requirement_id = :rid AND tc.project_id = :pid AND tc.deleted = 0
                        """, new MapSqlParameterSource()
                        .addValue("rid", origin.objectId())
                        .addValue("pid", origin.projectId()), Long.class);
                linked.forEach(cid -> casePaths.putIfAbsent(cid, "requirement->cases"));
            }
            case "defect" -> {
                defectPaths.putIfAbsent(origin.objectId(), "origin");
                if (origin.defectCaseId() != null) {
                    casePaths.putIfAbsent(origin.defectCaseId(), "defect->case");
                }
            }
            case "web_element" -> {
                elementPaths.putIfAbsent(origin.objectId(), "origin");
                String name = named.queryForObject(
                        "SELECT name FROM tp_web_element WHERE id = :id",
                        new MapSqlParameterSource("id", origin.objectId()), String.class);
                if (name != null) {
                    collectStepRefs(origin.projectId()).forEach((cid, refs) -> {
                        if (refs.contains(name)) {
                            casePaths.putIfAbsent(cid, "element->cases");
                        }
                    });
                }
            }
            default -> {
                // api_spec: its downstream picture is exactly what the impact
                // ledger recorded when the contract was saved.
            }
        }
    }

    private int followImpactLedger(String kind, long id,
                                   Map<Long, String> casePaths,
                                   Map<Long, String> requirementPaths) {
        List<Map<String, Object>> rows = named.queryForList("""
                SELECT downstream_object_type AS t, downstream_id AS i
                FROM tp_linkage_impact
                WHERE upstream_object_type = :kind AND upstream_object_id = :id
                """, new MapSqlParameterSource().addValue("kind", kind).addValue("id", id));
        for (Map<String, Object> row : rows) {
            String downstreamType = String.valueOf(row.get("t"));
            long downstreamId = ((Number) row.get("i")).longValue();
            if ("case".equals(downstreamType)) {
                casePaths.putIfAbsent(downstreamId, "impact-ledger");
            } else if ("requirement".equals(downstreamType)) {
                requirementPaths.putIfAbsent(downstreamId, "impact-ledger");
            }
        }
        return rows.size();
    }

    /** case id -> referenced element names, via anchors and the text dialect. */
    private Map<Long, Set<String>> collectStepRefs(long projectId) {
        Map<Long, Set<String>> byCase = new LinkedHashMap<>();
        for (Map<String, Object> row : named.queryForList(SELECT_STEP_REFS,
                new MapSqlParameterSource("pid", projectId))) {
            long caseId = ((Number) row.get("cid")).longValue();
            Set<String> refs = new LinkedHashSet<>(anchorRefs((String) row.get("anchor_text")));
            refs.addAll(anchorNormalizer.elementRefs((String) row.get("descr")));
            if (!refs.isEmpty()) {
                byCase.computeIfAbsent(caseId, k -> new LinkedHashSet<>()).addAll(refs);
            }
        }
        return byCase;
    }

    private Set<String> anchorRefs(String anchorText) {
        if (anchorText == null || anchorText.isBlank()) {
            return Set.of();
        }
        try {
            JsonNode node = objectMapper.readTree(anchorText);
            if (!"elem".equals(node.path("kind").asText(""))) {
                return Set.of();
            }
            LinkedHashSet<String> refs = new LinkedHashSet<>();
            String single = node.path("ref").asText("").trim();
            if (!single.isEmpty()) {
                refs.add(single);
            }
            for (JsonNode item : node.path("refs")) {
                String value = item.asText("").trim();
                if (!value.isEmpty()) {
                    refs.add(value);
                }
            }
            return refs;
        } catch (Exception unreadable) {
            return Set.of();
        }
    }

    private void addRequirementsOfCases(long projectId, Set<Long> caseIds,
                                        Map<Long, String> requirementPaths) {
        List<Long> ids = named.queryForList("""
                SELECT DISTINCT r.id FROM tp_case_requirement cr
                JOIN tp_requirement r ON r.id = cr.requirement_id
                WHERE cr.case_id IN (:cases) AND r.project_id = :pid AND r.deleted = 0
                """, new MapSqlParameterSource()
                .addValue("cases", List.copyOf(caseIds))
                .addValue("pid", projectId), Long.class);
        ids.forEach(rid -> requirementPaths.putIfAbsent(rid, "cases->requirements"));
    }

    private void addDefectsOfCases(long projectId, Set<Long> caseIds,
                                   Map<Long, String> defectPaths) {
        List<Long> ids = named.queryForList("""
                SELECT d.id FROM tp_defect d
                WHERE d.case_id IN (:cases) AND d.project_id = :pid
                """, new MapSqlParameterSource()
                .addValue("cases", List.copyOf(caseIds))
                .addValue("pid", projectId), Long.class);
        ids.forEach(did -> defectPaths.putIfAbsent(did, "cases->defects"));
    }

    private void addElementsOfCases(long projectId, Set<Long> caseIds,
                                    Map<Long, Set<String>> stepRefs,
                                    Map<Long, String> elementPaths) {
        Set<String> names = new LinkedHashSet<>();
        caseIds.forEach(cid -> names.addAll(stepRefs.getOrDefault(cid, Set.of())));
        if (names.isEmpty()) {
            return;
        }
        List<Long> ids = named.queryForList("""
                SELECT e.id FROM tp_web_element e
                WHERE e.project_id = :pid AND e.name IN (:names)
                """, new MapSqlParameterSource()
                .addValue("pid", projectId).addValue("names", List.copyOf(names)), Long.class);
        ids.forEach(eid -> elementPaths.putIfAbsent(eid, "cases->elements"));
    }

    private List<GraphImpactNode> labelCases(long projectId, Map<Long, String> paths) {
        if (paths.isEmpty()) {
            return List.of();
        }
        return named.queryForList("""
                        SELECT id, title, case_no FROM tp_test_case
                        WHERE id IN (:ids) AND project_id = :pid AND deleted = 0
                        """, params(projectId, paths.keySet()))
                .stream()
                .map(row -> new GraphImpactNode("case",
                        ((Number) row.get("id")).longValue(), projectId,
                        row.get("title") + "（" + row.get("case_no") + "）",
                        paths.get(((Number) row.get("id")).longValue())))
                .sorted(java.util.Comparator.comparingLong(GraphImpactNode::objectId))
                .toList();
    }

    private List<GraphImpactNode> labelRequirements(long projectId, Map<Long, String> paths) {
        if (paths.isEmpty()) {
            return List.of();
        }
        return named.queryForList("""
                        SELECT id, title FROM tp_requirement
                        WHERE id IN (:ids) AND project_id = :pid AND deleted = 0
                        """, params(projectId, paths.keySet()))
                .stream()
                .map(row -> new GraphImpactNode("requirement",
                        ((Number) row.get("id")).longValue(), projectId,
                        String.valueOf(row.get("title")),
                        paths.get(((Number) row.get("id")).longValue())))
                .sorted(java.util.Comparator.comparingLong(GraphImpactNode::objectId))
                .toList();
    }

    private List<GraphImpactNode> labelElements(long projectId, Map<Long, String> paths) {
        if (paths.isEmpty()) {
            return List.of();
        }
        return named.queryForList("""
                        SELECT id, name, page_key FROM tp_web_element
                        WHERE id IN (:ids) AND project_id = :pid
                        """, params(projectId, paths.keySet()))
                .stream()
                .map(row -> new GraphImpactNode("web_element",
                        ((Number) row.get("id")).longValue(), projectId,
                        row.get("name") + "（" + row.get("page_key") + "）",
                        paths.get(((Number) row.get("id")).longValue())))
                .sorted(java.util.Comparator.comparingLong(GraphImpactNode::objectId))
                .toList();
    }

    private List<GraphImpactNode> labelDefects(long projectId, Map<Long, String> paths) {
        if (paths.isEmpty()) {
            return List.of();
        }
        return named.queryForList("""
                        SELECT id, title FROM tp_defect
                        WHERE id IN (:ids) AND project_id = :pid
                        """, params(projectId, paths.keySet()))
                .stream()
                .map(row -> new GraphImpactNode("defect",
                        ((Number) row.get("id")).longValue(), projectId,
                        String.valueOf(row.get("title")),
                        paths.get(((Number) row.get("id")).longValue())))
                .sorted(java.util.Comparator.comparingLong(GraphImpactNode::objectId))
                .toList();
    }

    private MapSqlParameterSource params(long projectId, Set<Long> ids) {
        return new MapSqlParameterSource()
                .addValue("pid", projectId)
                .addValue("ids", List.copyOf(ids));
    }

}
