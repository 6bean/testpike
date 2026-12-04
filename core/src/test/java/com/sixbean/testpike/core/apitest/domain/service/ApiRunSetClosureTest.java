package com.sixbean.testpike.core.apitest.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import com.sixbean.testpike.core.apitest.api.dto.ApiCollectionInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetClosure;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPreviewStep;
import com.sixbean.testpike.core.apitest.api.dto.ClosureRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.CollectionSaveInput;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dependency-closure one-click for a single interface : the closure is
 * the minimal earlier producer set of every referenced pool key, computed from
 * the same plan grammar the launch preview uses — the client never supplies it.
 * Covers transitive predecessors in tree order, keys with no earlier producer,
 * pool-seeded keys, the subset launch shape and the honest refusal.
 */
@SpringBootTest(classes = CoreApplication.class)
class ApiRunSetClosureTest {

    @Autowired
    private ApiRunSetService apiRunSetService;

    @Autowired
    private ApiRequestService apiRequestService;

    @Autowired
    private ApiCollectionService apiCollectionService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final java.util.List<Long> projectIds = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    @AfterEach
    void sweepProjectFixtures() {
        ProjectFixtureRig.sweep(jdbcTemplate, projectIds);
    }

    @BeforeEach
    void seedOnlineExecutor() {
        SharedDbFixtureSweep.seedCapableExecutor(jdbcTemplate, "ex-cl");
    }

    @AfterEach
    void sweepOnlineExecutor() {
        SharedDbFixtureSweep.executorsByNamePrefixes(jdbcTemplate, "ex-cl");
    }

    private long createProject(String code) {
        return ProjectFixtureRig.createSelfHeal(jdbcTemplate, projectService, 1L,
                projectIds, "项目" + code, code); // no-cjk-keep: fixture business text
    }

    private ApiCollectionInfo createCollection(long projectId, String name) {
        return apiCollectionService.create(1L, new CollectionSaveInput(projectId, 0L, name, null));
    }

    private ApiRequestInfo createRequest(long collectionId, String name, String method,
                                         String path, String body, String assertions) {
        return apiRequestService.create(1L, new RequestSaveInput(collectionId, name, method,
                path, null, body, null, assertions));
    }

    private static String extractRow(String saveAs) {
        return "[{\"type\":\"extract\",\"saveAs\":\"" + saveAs + "\",\"path\":\"$.data.value\"}]";
    }

    private long createEnv(long projectId, String baseUrl) {
        return jdbcTemplate.queryForObject("INSERT INTO tp_project_env (project_id, name, base_url) "
                + "VALUES (?, ?, ?) RETURNING id", Long.class, projectId, "env-" + baseUrl, baseUrl);
    }

    private void seedCollectionPool(long collectionId, String varsJson) {
        jdbcTemplate.update("UPDATE tp_apitest_collection SET vars_json = ?::jsonb WHERE id = ?",
                varsJson, collectionId);
    }

    @Test
    void closure_walks_transitive_predecessors_in_tree_order() {
        long projectId = createProject("CL1");
        ApiCollectionInfo collection = createCollection(projectId, "下单链");
        ApiRequestInfo login = createRequest(collection.id(), "登录", "POST", "/auth/login",
                null, extractRow("token"));
        ApiRequestInfo cart = createRequest(collection.id(), "购物车", "GET", "/cart",
                "{\"t\":\"{{VAR:token}}\"}", extractRow("cartId"));
        ApiRequestInfo order = createRequest(collection.id(), "下单", "POST", "/orders",
                "{\"c\":\"{{VAR:cartId}}\"}", null);
        createRequest(collection.id(), "健康检查", "GET", "/health", null, null);

        ApiRunSetClosure closure = apiRunSetService.closure(collection.id(), order.id());

        assertEquals(collection.id(), closure.collectionId());
        assertEquals(order.id(), closure.requestId());
        assertEquals(List.of(login.id(), cart.id()),
                closure.predecessors().stream().map(ApiRunSetPreviewStep::requestId).toList(),
                "transitive producers come back in tree order, the unrelated hop stays out");
        assertEquals(2, closure.extraRuns());
        assertTrue(closure.missingKeys().isEmpty());
        assertEquals(List.of(1, 2),
                closure.predecessors().stream().map(ApiRunSetPreviewStep::seqNo).toList(),
                "seq numbers are the collection tree positions the chain card draws");
    }

    @Test
    void closure_reports_keys_without_earlier_producer() {
        long projectId = createProject("CL2");
        ApiCollectionInfo collection = createCollection(projectId, "外部变量");
        ApiRequestInfo order = createRequest(collection.id(), "下单", "POST", "/orders",
                "{\"u\":\"{{VAR:ghost}}\"}", null);

        ApiRunSetClosure closure = apiRunSetService.closure(collection.id(), order.id());

        assertTrue(closure.predecessors().isEmpty(),
                "no hop in the collection produces the key, no predecessor is invented");
        assertEquals(List.of("ghost"), closure.missingKeys());
        assertEquals(0, closure.extraRuns());
    }

    @Test
    void closure_skips_keys_already_seeded_in_collection_pool() {
        long projectId = createProject("CL3");
        ApiCollectionInfo collection = createCollection(projectId, "池预置");
        createRequest(collection.id(), "登录", "POST", "/auth/login", null, extractRow("token"));
        ApiRequestInfo order = createRequest(collection.id(), "下单", "POST", "/orders",
                "{\"t\":\"{{VAR:token}}\"}", null);
        seedCollectionPool(collection.id(), "{\"token\":\"seeded\"}");

        ApiRunSetClosure closure = apiRunSetService.closure(collection.id(), order.id());

        assertTrue(closure.predecessors().isEmpty(),
                "a pool-seeded key needs no prefix hop");
        assertTrue(closure.missingKeys().isEmpty());
    }

    @Test
    void closure_run_pins_only_the_closure_subset() {
        long projectId = createProject("CL4");
        ApiCollectionInfo collection = createCollection(projectId, "最小闭包");
        ApiRequestInfo login = createRequest(collection.id(), "登录", "POST", "/auth/login",
                null, extractRow("token"));
        ApiRequestInfo order = createRequest(collection.id(), "下单", "POST", "/orders",
                "{\"t\":\"{{VAR:token}}\"}", null);
        createRequest(collection.id(), "健康检查", "GET", "/health", null, null);
        long envId = createEnv(projectId, "https://cl4.test");

        ApiRunSetInfo set = apiRunSetService.createClosureRun(1L,
                new ClosureRunCreateInput(collection.id(), envId, "带前置", "CHAIN_DEP_ONLY",
                        order.id()));

        assertNotNull(set.id());
        assertEquals(2, set.totalSteps(), "predecessor + target only, the unrelated hop stays out");
        List<Long> childIds = apiRunSetService.childRunIds(set.id());
        assertEquals(2, childIds.size());
        assertEquals(List.of(login.id(), order.id()),
                jdbcTemplate.queryForList(
                        "SELECT request_id FROM tp_apitest_run WHERE run_set_id = ? ORDER BY seq_no",
                        Long.class, set.id()),
                "pinned child rows keep the collection tree order");
        assertEquals(envId, set.envId());
        assertEquals("CHAIN_DEP_ONLY", set.interruptionMode());
    }

    @Test
    void closure_run_refuses_uncloseable_key_by_name() {
        long projectId = createProject("CL5");
        ApiCollectionInfo collection = createCollection(projectId, "补不齐");
        ApiRequestInfo order = createRequest(collection.id(), "下单", "POST", "/orders",
                "{\"u\":\"{{VAR:ghost}}\"}", null);
        long envId = createEnv(projectId, "https://cl5.test");

        ServiceException refused = assertThrows(ServiceException.class,
                () -> apiRunSetService.createClosureRun(1L,
                        new ClosureRunCreateInput(collection.id(), envId, "", null, order.id())));

        assertEquals(BizErrorCode.VALIDATION_ERROR, refused.getCode());
        assertTrue(refused.getMessage().contains("ghost"),
                "the sentence names the offending key: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("下单"),
                "the sentence names the interface: " + refused.getMessage());
        assertEquals(0L, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tp_apitest_run_set WHERE collection_id = ?",
                Long.class, collection.id()), "refusal opens no ledger");
    }

    @Test
    void closure_rejects_request_outside_the_collection() {
        long projectId = createProject("CL6");
        ApiCollectionInfo collection = createCollection(projectId, "本集合");
        createRequest(collection.id(), "登录", "POST", "/auth/login", null, extractRow("token"));
        ApiCollectionInfo other = createCollection(projectId, "别集合");
        ApiRequestInfo foreign = createRequest(other.id(), "别处", "GET", "/other", null, null);

        ServiceException refused = assertThrows(ServiceException.class,
                () -> apiRunSetService.closure(collection.id(), foreign.id()));
        assertEquals(BizErrorCode.NOT_FOUND, refused.getCode());
    }
}
