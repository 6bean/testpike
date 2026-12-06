package com.sixbean.testpike.core.cases.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * L2 pin for the single-source project key catalog feeding plain-reference
 * auto-assembly: ENV keys are the top-level names of every environment
 * config_json of the project, DATA keys are enabled pool item names, CRED
 * keys are enabled credential keys. Catalog reads isolate the database at
 * this layer (red line: mock only here; dispatch-chain tests stay real).
 */
class ProjectReferenceKeyCatalogTest {

    private static final long PROJECT_ID = 7L;

    /** Catalog rows per table, keyed by the SQL's FROM table name. */
    private static JdbcTemplate stub(Map<String, List<String>> rowsByTable) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), any())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            for (Map.Entry<String, List<String>> entry : rowsByTable.entrySet()) {
                if (sql.contains(entry.getKey())) {
                    return entry.getValue();
                }
            }
            throw new AssertionError("catalog asked an unexpected query: " + sql);
        });
        return jdbc;
    }

    private static ProjectReferenceKeyCatalog catalog(JdbcTemplate jdbc) {
        return new ProjectReferenceKeyCatalog(jdbc, new ObjectMapper());
    }

    @Test
    void enumeratesThreeFamiliesPerProjectWithEnvUnionDeduplicated() {
        JdbcTemplate jdbc = stub(Map.of(
                "tp_project_env", List.of(
                        "{\"baseUrl\":\"x\",\"token\":\"y\"}",
                        "{\"baseUrl\":\"x\",\"apiPath\":\"z\"}"),
                "tp_data_pool_item", List.of("userA", "userB"),
                "tp_credential", List.of("gitlabToken")));
        Map<String, List<String>> catalog = catalog(jdbc).keysByFamily(PROJECT_ID);
        assertEquals(List.of("apiPath", "baseUrl", "token"), catalog.get("ENV"));
        assertEquals(List.of("userA", "userB"), catalog.get("DATA"));
        assertEquals(List.of("gitlabToken"), catalog.get("CRED"));
    }

    @Test
    void keepsOnlyActiveRowsAndToleratesEnvRowsWithoutConfig() {
        java.util.List<String> executedSql = new java.util.ArrayList<>();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), any())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            executedSql.add(sql);
            if (sql.contains("tp_project_env")) {
                return java.util.Arrays.asList("", null, "{\"onlyKey\":\"v\"}");
            }
            if (sql.contains("tp_data_pool_item")) {
                return List.of("named");
            }
            return List.of("credX");
        });
        Map<String, List<String>> catalog = catalog(jdbc).keysByFamily(PROJECT_ID);
        assertEquals(List.of("onlyKey"), catalog.get("ENV"));
        assertEquals(List.of("named"), catalog.get("DATA"));
        assertEquals(List.of("credX"), catalog.get("CRED"));
        String dataSql = executedSql.stream().filter(s -> s.contains("tp_data_pool_item"))
                .findFirst().orElseThrow();
        String credSql = executedSql.stream().filter(s -> s.contains("tp_credential"))
                .findFirst().orElseThrow();
        assertTrue(dataSql.contains("status = 1"), "pool items must read enabled rows only: " + dataSql);
        assertTrue(credSql.contains("status = 1"), "credentials must read enabled rows only: " + credSql);
    }

    @Test
    void refusesMalformedEnvConfigWithProjectContext() {
        JdbcTemplate jdbc = stub(Map.of(
                "tp_project_env", List.of("{not-json"),
                "tp_data_pool_item", List.of(),
                "tp_credential", List.of()));
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> catalog(jdbc).keysByFamily(PROJECT_ID));
        assertTrue(failure.getMessage().contains(String.valueOf(PROJECT_ID)),
                "refusal must name the project for the operator: " + failure.getMessage());
    }

    @Test
    void catalogFeedsAssemblerWithUniqueHitAndCrossFamilyAmbiguity() {
        JdbcTemplate jdbc = stub(Map.of(
                "tp_project_env", List.of("{\"baseUrl\":\"x\",\"shared\":\"e\"}"),
                "tp_data_pool_item", List.of("shared"),
                "tp_credential", List.of("gitlabToken")));
        Map<String, List<String>> catalog = catalog(jdbc).keysByFamily(PROJECT_ID);
        PlainReferenceAssemblyResult result = new PlainReferenceAutoAssembler()
                .assemble("open baseUrl with shared login", catalog);
        assertEquals(1, result.hits().size(), "unique ENV token must decorate");
        assertEquals("{{ENV:baseUrl}}", result.hits().get(0).canonical());
        assertEquals(1, result.candidates().size(), "same spelling in ENV and DATA must ask once");
        assertEquals(List.of("{{DATA:shared}}", "{{ENV:shared}}"),
                result.candidates().get(0).proposalForms());
        assertTrue(!result.assembledText().contains("{{ENV:shared}}"),
                "ambiguous token must never be decorated silently");
    }
}
