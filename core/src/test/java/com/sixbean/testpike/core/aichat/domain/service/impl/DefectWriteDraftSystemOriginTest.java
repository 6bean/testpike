package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.support.RoamFixtureHarness;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The defect-draft door for system-origin cards (the roam close-loop producer):
 * a page-level emitter posts a proposal with no chat session, so the landing
 * strategy must read the stored project anchor instead of dereferencing a
 * session id that does not exist. Confirmed rows then run through the very same
 * defect chain the defect page uses — the card states the write, the chain owns
 * the decision.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DefectWriteDraftSystemOriginTest {

    @Autowired
    private SystemDraftService systemDraftService;
    @Autowired
    private DefectWriteDraftStrategy defectWriteDraftStrategy;
    @Autowired
    private RoamFixtureHarness harness;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void aSystemOriginCardWithoutASessionStillLandsInTheAnchoredProject() {
        long projectId = harness.openProject("缺陷草案项目");
        long draftId = systemDraftService.postStructuredDraft(projectId,
                DraftObjectType.DEFECT_WRITE.wireName,
                "漫游发现页面死链：/cart/missing",
                "{\"title\":\"漫游发现的页面死链：/cart/missing\","
                        + "\"description\":\"漫游运行在页面 /cart 检测到死链。\",\"severity\":3}",
                null);

        assertNotNull(defectWriteDraftStrategy.land(loadDraft(draftId), 1L),
                "landing reports the fresh row version the next echo anchors on");
        assertEquals(1, count("SELECT COUNT(*) FROM tp_defect WHERE project_id = ?", projectId),
                "the confirmed card writes exactly one defect through the shared chain");
        assertEquals(1, count("SELECT COUNT(*) FROM tp_defect WHERE id = (SELECT target_id"
                        + " FROM tp_ai_chat_draft WHERE id = ?)", draftId),
                "the produced defect id pins back onto the ledger row");
    }

    @Test
    void anUnanchoredCardRefusesWithActionableWordsInsteadOfCrashing() {
        Map<String, Object> orphan = new HashMap<>();
        orphan.put("id", 1L);
        orphan.put("session_id", null);
        orphan.put("project_id", null);
        orphan.put("target_id", null);
        orphan.put("payload_json", "{\"title\":\"无归属草案\"}");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> defectWriteDraftStrategy.land(orphan, 1L));
        assertTrue(refusal.getMessage().contains("no owning project"),
                "the refusal must name the missing anchor: " + refusal.getMessage());
    }

    private Map<String, Object> loadDraft(long draftId) {
        return jdbcTemplate.queryForMap(
                "SELECT id, session_id, message_id, project_id, object_type, target_id,"
                        + " base_version, schema_version, payload_json::text AS payload_json"
                        + " FROM tp_ai_chat_draft WHERE id = ?", draftId);
    }

    private int count(String sql, Object arg) {
        Integer rows = jdbcTemplate.queryForObject(sql, Integer.class, arg);
        return rows == null ? 0 : rows;
    }

    @AfterEach
    void cleanupFixtureRows() {
        for (Long projectId : harness.projectIds()) {
            jdbcTemplate.update("DELETE FROM tp_defect WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_ai_chat_draft WHERE project_id = ?", projectId);
        }
        harness.release();
    }
}
