package com.sixbean.testpike.core.apiaccess.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Governance row opening the paged knowledge-graph read through the dialogue
 * pass-through door (migration V714). The door may serve this entry because the
 * endpoint itself adjudicates the project anchor: it refuses a claimed projectId
 * that differs from the project the kernel resolved from the origin row, so the
 * reach set can never be pulled across a project boundary from the conversation.
 *
 * <p>Registered shape mirrors the dead-letter read precedent: scope_verified=1,
 * reachable=1 and a non-blank plain-words description. The invariant this test
 * guards the other way: the anchor-less full-graph route must never gain a
 * reachable registration — an entry without a project anchor stays fail-closed.
 *
 * <p>Real slot database, no mocks: this asserts the migration landed, which a
 * unit-level policy fixture cannot cover.
 */
@SpringBootTest(classes = CoreApplication.class)
class LinkageGraphDoorGovernanceSeedTest {

    private static final String DOOR_KEY = "GET /internal/linkage-impacts/graph/page";

    private static final String ANCHORLESS_KEY = "GET /internal/linkage-impacts/graph";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void pagedGraphDoorIsRegisteredVerifiedReachableWithPlainWords() {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT scope_verified, reachable, ai_desc FROM tp_ai_api_access_governance"
                        + " WHERE endpoint_key = ?", DOOR_KEY);
        assertEquals(1, ((Number) row.get("scope_verified")).intValue(),
                DOOR_KEY + " 缺少归属核验登记（scope_verified=1）");
        assertEquals(1, ((Number) row.get("reachable")).intValue(),
                DOOR_KEY + " 被登记为不可达，对话读不到图谱波及");
        assertNotNull(row.get("ai_desc"), DOOR_KEY + " 缺可读说明（ai_desc）");
        assertFalse(String.valueOf(row.get("ai_desc")).isBlank(),
                DOOR_KEY + " 的说明为空，目录里模型读不到指引");
    }

    @Test
    void anchorlessFullGraphRouteStaysUnopened() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT reachable FROM tp_ai_api_access_governance WHERE endpoint_key = ?", ANCHORLESS_KEY);
        for (Map<String, Object> row : rows) {
            assertEquals(0, ((Number) row.get("reachable")).intValue(),
                    ANCHORLESS_KEY + " 无归属锚，不允许被登记为对话可达");
        }
    }
}
