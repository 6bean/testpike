package com.sixbean.testpike.core.linkage.domain.service;

import com.sixbean.testpike.common.linkage.GraphImpactNode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Owned-row fixture factory shared by every graph-read test in this package.
 * Rows are inserted under unique nanoTime markers and deleted by id in
 * {@link #cleanup()} — the suites never truncate shipped baseline tables.
 */
class LinkageGraphFixtures {

    private final NamedParameterJdbcTemplate named;
    private final List<Long> createdProjects = new ArrayList<>();
    private final List<Long> createdRequirements = new ArrayList<>();
    private final List<Long> createdCases = new ArrayList<>();
    private final List<Long> createdSteps = new ArrayList<>();
    private final List<Long> createdLinks = new ArrayList<>();
    private final List<Long> createdDefects = new ArrayList<>();
    private final List<Long> createdElements = new ArrayList<>();
    private final List<Long> createdSpecs = new ArrayList<>();
    private final List<Long> createdImpacts = new ArrayList<>();

    LinkageGraphFixtures(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** Delete every fixture row this instance created, children before parents. */
    void cleanup() {
        deleteByIds("tp_linkage_impact", createdImpacts);
        deleteByIds("tp_defect", createdDefects);
        deleteByIds("tp_case_step", createdSteps);
        deleteByIds("tp_case_requirement", createdLinks);
        deleteByIds("tp_test_case", createdCases);
        deleteByIds("tp_requirement", createdRequirements);
        deleteByIds("tp_web_element", createdElements);
        deleteByIds("tp_api_spec", createdSpecs);
        deleteByIds("tp_project", createdProjects);
    }

    long newProject(String tag) {
        // tp_project.code is varchar(20): keep the unique marker short.
        String code = "GI-" + (System.nanoTime() % 1_000_000_000L);
        return insertAndFetchId(
                "INSERT INTO tp_project(name, code) VALUES (:name, :code)",
                new MapSqlParameterSource().addValue("name", "图谱链测项目" + tag).addValue("code", code),
                "SELECT id FROM tp_project WHERE code = :code", createdProjects);
    }

    long newRequirement(long projectId, String title) {
        return insertAndFetchId(
                "INSERT INTO tp_requirement(project_id, title, deleted) VALUES (:pid, :title, 0)",
                new MapSqlParameterSource().addValue("pid", projectId).addValue("title", title),
                "SELECT id FROM tp_requirement WHERE title = :title", createdRequirements);
    }

    long newCase(long projectId, String title) {
        String caseNo = "GI-C-" + (System.nanoTime() % 1_000_000_000L);
        return insertAndFetchId(
                "INSERT INTO tp_test_case(case_no, project_id, title, deleted) VALUES (:no, :pid, :title, 0)",
                new MapSqlParameterSource().addValue("no", caseNo)
                        .addValue("pid", projectId).addValue("title", title),
                "SELECT id FROM tp_test_case WHERE case_no = :no", createdCases);
    }

    void linkCaseRequirement(long caseId, long requirementId) {
        insertAndFetchId(
                "INSERT INTO tp_case_requirement(case_id, requirement_id) VALUES (:cid, :rid)",
                new MapSqlParameterSource().addValue("cid", caseId).addValue("rid", requirementId),
                "SELECT id FROM tp_case_requirement WHERE case_id = :cid AND requirement_id = :rid",
                createdLinks);
    }

    void addStep(long caseId, String description, String anchorJson) {
        insertAndFetchId(
                "INSERT INTO tp_case_step(case_id, step_no, description, anchor) "
                        + "VALUES (:cid, 1, :descr, CAST(:anchor AS jsonb))",
                new MapSqlParameterSource().addValue("cid", caseId)
                        .addValue("descr", description).addValue("anchor", anchorJson),
                "SELECT max(id) FROM tp_case_step WHERE case_id = :cid AND description = :descr",
                createdSteps);
    }

    long newElement(long projectId, String name) {
        return insertAndFetchId(
                "INSERT INTO tp_web_element(project_id, name, page_key) VALUES (:pid, :name, :page)",
                new MapSqlParameterSource().addValue("pid", projectId)
                        .addValue("name", name).addValue("page", "gi_page"),
                "SELECT id FROM tp_web_element WHERE project_id = :pid AND name = :name",
                createdElements);
    }

    long newDefect(long projectId, long caseId, String title) {
        return insertAndFetchId(
                "INSERT INTO tp_defect(project_id, case_id, title, reporter_id) VALUES (:pid, :cid, :title, 1)",
                new MapSqlParameterSource().addValue("pid", projectId)
                        .addValue("cid", caseId).addValue("title", title),
                "SELECT id FROM tp_defect WHERE title = :title", createdDefects);
    }

    long newApiSpec(long projectId, String name) {
        return insertAndFetchId(
                "INSERT INTO tp_api_spec(project_id, name, spec_format, spec_text, content_sha256, endpoints) "
                        + "VALUES (:pid, :name, 'openapi3-json', '{}', '0', CAST('[]' AS jsonb))",
                new MapSqlParameterSource().addValue("pid", projectId).addValue("name", name),
                "SELECT id FROM tp_api_spec WHERE name = :name", createdSpecs);
    }

    void addImpactRow(String upstreamType, long upstreamId, String downstreamType, long downstreamId) {
        String edgeKey = upstreamType + "->" + downstreamType + ":gi" + System.nanoTime();
        insertAndFetchId(
                "INSERT INTO tp_linkage_impact(edge_key, upstream_object_type, upstream_object_id, "
                        + "downstream_object_type, downstream_id, disposition_strategy) "
                        + "VALUES (:ek, :ut, :uid, :dt, :did, 'mark_only')",
                new MapSqlParameterSource().addValue("ek", edgeKey)
                        .addValue("ut", upstreamType).addValue("uid", upstreamId)
                        .addValue("dt", downstreamType).addValue("did", downstreamId),
                "SELECT id FROM tp_linkage_impact WHERE edge_key = :ek", createdImpacts);
    }

    private long insertAndFetchId(String insertSql, MapSqlParameterSource params,
                                  String selectSql, List<Long> collector) {
        named.update(insertSql, params);
        Long id = named.queryForObject(selectSql, params, Long.class);
        collector.add(id);
        return id;
    }

    private void deleteByIds(String table, List<Long> ids) {
        if (!ids.isEmpty()) {
            named.update("DELETE FROM " + table + " WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", List.copyOf(ids)));
            ids.clear();
        }
    }

    /** Locate one reached node by row id (facet lists are unordered per contract). */
    static Optional<GraphImpactNode> find(List<GraphImpactNode> nodes, long id) {
        return nodes.stream().filter(n -> n.objectId() == id).findFirst();
    }
}
