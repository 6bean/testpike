package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.linkage.api.dto.UpstreamOwnership;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Upstream ownership resolution contract for every ledger member kind.
 * The impact ledger stores no project column, so the urge scan and the
 * pending-impact panel can only route a row once this component resolves
 * the owning project (and creator where the table keeps one) from the
 * object row itself. The four kinds added here (doc / api_spec / mock /
 * perf_scenario) share their table binding with the orphan-edge scan
 * single source instead of keeping a second private table — the old
 * private two-row map is what left 117 pending rows unresolvable.
 */
@SpringBootTest(classes = CoreApplication.class)
class LinkageUpstreamOwnershipTest {

    @Autowired
    private LinkageUpstreamOwnership ownership;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    private final List<Long> ownedProjectIds = new ArrayList<>();
    private final List<Long> ownedDocumentIds = new ArrayList<>();
    private final List<Long> ownedSpecIds = new ArrayList<>();
    private final List<Long> ownedSpaceIds = new ArrayList<>();
    private final List<Long> ownedStubIds = new ArrayList<>();
    private final List<Long> ownedPerfIds = new ArrayList<>();
    private final List<Long> ownedEnvIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (!ownedStubIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_mock_stub WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedStubIds));
        }
        if (!ownedSpaceIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_mock_space WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedSpaceIds));
        }
        if (!ownedPerfIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_perf_scenario WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedPerfIds));
        }
        // env last among perf-domain rows: tp_perf_scenario references it
        if (!ownedEnvIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_project_env WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedEnvIds));
        }
        if (!ownedDocumentIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_document WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedDocumentIds));
        }
        if (!ownedSpecIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_api_spec WHERE id IN (:ids)",
                    new MapSqlParameterSource("ids", ownedSpecIds));
        }
        if (!ownedProjectIds.isEmpty()) {
            SharedDbFixtureSweep.byProject(jdbc.getJdbcTemplate(),
                    ownedProjectIds.stream().mapToLong(Long::longValue).toArray());
            ownedProjectIds.clear();
        }
    }

    private long seedProject() {
        long id = 981_000_000L + System.nanoTime() % 100_000L;
        ownedProjectIds.add(id);
        jdbc.update("INSERT INTO tp_project (id, name, code) OVERRIDING SYSTEM VALUE "
                        + "VALUES (:id, :name, :code)",
                new MapSqlParameterSource("id", id)
                        .addValue("name", "联动归属四型夹具项目" + id)
                        .addValue("code", "LNOQ" + id));
        return id;
    }

    private long seedDocument(long projectId, String title) {
        long id = 982_000_000L + System.nanoTime() % 100_000L;
        ownedDocumentIds.add(id);
        jdbc.update("INSERT INTO tp_document (id, project_id, name, file_hash) "
                        + "OVERRIDING SYSTEM VALUE VALUES (:id, :pid, :name, :hash)",
                new MapSqlParameterSource("id", id)
                        .addValue("pid", projectId)
                        .addValue("name", title)
                        .addValue("hash", "lnoqhash" + id));
        return id;
    }

    private long seedApiSpec(long projectId, String name) {
        long id = 983_000_000L + System.nanoTime() % 100_000L;
        ownedSpecIds.add(id);
        jdbc.update("INSERT INTO tp_api_spec (id, project_id, name, spec_format, spec_text, "
                        + "content_sha256, endpoints) OVERRIDING SYSTEM VALUE "
                        + "VALUES (:id, :pid, :name, 'openapi3-json', :text, :hash, '[]'::jsonb)",
                new MapSqlParameterSource("id", id)
                        .addValue("pid", projectId)
                        .addValue("name", name)
                        .addValue("text", "{\"openapi\":\"3.0.0\"}")
                        .addValue("hash", "lnoqspec" + id));
        return id;
    }

    private long seedMockChain(long projectId, String stubName) {
        long spaceId = 984_000_000L + System.nanoTime() % 100_000L;
        ownedSpaceIds.add(spaceId);
        jdbc.update("INSERT INTO tp_mock_space (id, project_id, name, space_key) "
                        + "OVERRIDING SYSTEM VALUE VALUES (:id, :pid, :name, :key)",
                new MapSqlParameterSource("id", spaceId)
                        .addValue("pid", projectId)
                        .addValue("name", "联动归属夹具空间" + spaceId)
                        .addValue("key", "lnoq" + spaceId));
        long stubId = 985_000_000L + System.nanoTime() % 100_000L;
        ownedStubIds.add(stubId);
        jdbc.update("INSERT INTO tp_mock_stub (id, space_id, name, method, path_pattern) "
                        + "OVERRIDING SYSTEM VALUE VALUES (:id, :sid, :name, 'GET', :path)",
                new MapSqlParameterSource("id", stubId)
                        .addValue("sid", spaceId)
                        .addValue("name", stubName)
                        .addValue("path", "/lnoq/" + stubId));
        return stubId;
    }

    private long seedPerfScenario(long projectId, String name) {
        long envId = 993_000_000L + System.nanoTime() % 100_000L;
        ownedEnvIds.add(envId);
        jdbc.update("INSERT INTO tp_project_env (id, project_id, name)"
                        + " OVERRIDING SYSTEM VALUE VALUES (:id, :pid, :name)",
                new MapSqlParameterSource("id", envId)
                        .addValue("pid", projectId)
                        .addValue("name", "联动归属夹具环境" + envId));
        long id = 986_000_000L + System.nanoTime() % 100_000L;
        ownedPerfIds.add(id);
        jdbc.update("INSERT INTO tp_perf_scenario (id, project_id, env_id, name, pressure_model, "
                        + "pressure_config, steps_json) OVERRIDING SYSTEM VALUE "
                        + "VALUES (:id, :pid, :eid, :name, 'CONSTANT_RPS', '{}'::jsonb, '[]'::jsonb)",
                new MapSqlParameterSource("id", id)
                        .addValue("pid", projectId)
                        .addValue("eid", envId)
                        .addValue("name", name));
        return id;
    }

    @Test
    void knowsCoversEveryLedgerUpstreamKind() {
        for (String kind : List.of("case", "requirement", "doc", "api_spec", "mock",
                "perf_scenario")) {
            assertTrue(ownership.knows(kind),
                    "pending impact rows of kind " + kind + " must be routable to a project");
        }
        assertFalse(ownership.knows("web_element"),
                "tokens outside the shared table binding stay unknown");
        assertFalse(ownership.knows(null));
    }

    @Test
    void docResolvesProjectAndTitleThroughItsNameColumn() {
        long projectId = seedProject();
        long docId = seedDocument(projectId, "联动归属夹具文档");
        Optional<UpstreamOwnership> resolved = ownership.resolve("doc", docId);
        assertTrue(resolved.isPresent(), "doc upstream must resolve once the table is bound");
        assertEquals(projectId, resolved.get().projectId());
        assertEquals("联动归属夹具文档", resolved.get().title());
    }

    @Test
    void apiSpecResolvesProjectAndTitleThroughItsNameColumn() {
        long projectId = seedProject();
        long specId = seedApiSpec(projectId, "联动归属夹具契约");
        Optional<UpstreamOwnership> resolved = ownership.resolve("api_spec", specId);
        assertTrue(resolved.isPresent());
        assertEquals(projectId, resolved.get().projectId());
        assertEquals("联动归属夹具契约", resolved.get().title());
    }

    @Test
    void mockResolvesProjectViaItsSpaceHop() {
        long projectId = seedProject();
        long stubId = seedMockChain(projectId, "联动归属夹具桩");
        Optional<UpstreamOwnership> resolved = ownership.resolve("mock", stubId);
        assertTrue(resolved.isPresent(), "mock rows own their project through the space hop");
        assertEquals(projectId, resolved.get().projectId());
        assertEquals("联动归属夹具桩", resolved.get().title());
        assertNull(resolved.get().createdBy(),
                "the stub table keeps no creator column; absence must stay honest");
    }

    @Test
    void perfScenarioResolvesProjectWithoutFabricatingACreator() {
        long projectId = seedProject();
        long perfId = seedPerfScenario(projectId, "联动归属夹具压测");
        Optional<UpstreamOwnership> resolved = ownership.resolve("perf_scenario", perfId);
        assertTrue(resolved.isPresent());
        assertEquals(projectId, resolved.get().projectId());
        assertEquals("联动归属夹具压测", resolved.get().title());
        assertNull(resolved.get().createdBy());
    }

    @Test
    void missingObjectRowStaysEmpty() {
        assertTrue(ownership.resolve("doc", 987_999_999L).isEmpty());
        assertTrue(ownership.resolve("mock", 987_999_998L).isEmpty());
        assertTrue(ownership.resolve("web_element", 1L).isEmpty());
    }
}
