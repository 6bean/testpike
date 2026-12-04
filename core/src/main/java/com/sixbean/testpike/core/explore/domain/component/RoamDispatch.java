package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ExploreEnvelopeContract;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.executor.domain.component.ProdBlacklistGuard;
import com.sixbean.testpike.core.executor.domain.component.ProductionDispatchDoor;
import com.sixbean.testpike.core.executor.domain.component.ProductionRefusalWordings;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Roam-testing dispatch door : turns one task-level goal (a flow description
 * plus a start URL) into an explore session through the SAME
 * {@link ExploreService#create} chain the surveys use — no second INSERT path —
 * plus exactly one running row in {@code tp_roam_run}.
 * <p>The goal text carries {@link ExploreEnvelopeContract#ROAM_GOAL_PREFIX} so
 * the step relay can route process frames onto the roam channel while the
 * session budget snapshot keeps flowing from the one existing
 * budget-policy source (the walk consumes what the session already froze).
 * <p>{@code rules_snapshot} freezes the merged roam rules at dispatch time
 * (start url, page/deadline budgets from the hot keys, production guard state);
 * a later key edit never rewrites a run in flight — consumers read this column.
 * <p>Production hosts (start URL host hitting {@code testpike.prod-blacklist})
 * stay refused while {@code explore.roam.allow-prod} is off; the refusal names
 * the matched host, the settings path and the key literal (error-guidance
 * posture: cause + where to change + what to change).
 */
@Component
public class RoamDispatch {

    /** Hot keys of the roam family, seeded by the install baseline. */
    static final String KEY_ALLOW_PROD = "explore.roam.allow-prod";
    static final String KEY_MAX_PAGES = "explore.roam.max-pages";
    static final String KEY_DEADLINE_SECONDS = "explore.roam.deadline-seconds";

    static final int SHIPPED_MAX_PAGES = 20;
    static final int SHIPPED_DEADLINE_SECONDS = 1800;

    /** Per-family wording slots for the shared production-host refusal door. */
    private static final ProductionRefusalWordings PRODUCTION_WORDINGS =
            new ProductionRefusalWordings("探索测试", "起始地址", "自主漫游", "探索", "起始地址");

    private final ExploreService exploreService;
    private final ProdBlacklistGuard prodBlacklistGuard;
    private final ProductionDispatchDoor productionDispatchDoor;
    private final SystemConfigReader configReader;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public RoamDispatch(ExploreService exploreService,
                        ProdBlacklistGuard prodBlacklistGuard,
                        ProductionDispatchDoor productionDispatchDoor,
                        SystemConfigReader configReader,
                        NamedParameterJdbcTemplate jdbc,
                        ObjectMapper objectMapper) {
        this.exploreService = exploreService;
        this.prodBlacklistGuard = prodBlacklistGuard;
        this.productionDispatchDoor = productionDispatchDoor;
        this.configReader = configReader;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * Dispatch one roam session from a task-level goal.
     *
     * @param operatorId     acting user id (session audit trail)
     * @param projectId      project owning the run and the anomaly ledger
     * @param targetText     plain-language goal of the roam (e.g. walk the checkout flow)
     * @param startUrl       entry URL of the walk
     * @param loginStateName optional registered login state to carry
     * @return the new roam-run ledger row id
     */
    public long dispatch(long operatorId, long projectId, String targetText,
                         String startUrl, String loginStateName) {
        String goal = buildGoal(targetText);
        String url = startUrl == null ? "" : startUrl.strip();
        if (url.isEmpty()) {
            throw new ServiceException(
                    "探索测试未发起：起始地址为空。请填写本次漫游的入口页面地址（如 https://shop.example.test/checkout）"
                            + "——整条漫游从该地址出发，在页面内自主点击直至达成目标。",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("explore.roam.start_url_missing");
        }
        productionDispatchDoor.refuseProductionHost(url, KEY_ALLOW_PROD, PRODUCTION_WORDINGS);
        long sessionId = exploreService.create(operatorId, projectId,
                new ExploreCreateInput(goal, url, null, null, loginStateName));
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("projectId", projectId)
                .addValue("sessionId", sessionId)
                .addValue("target", goal.substring(
                        ExploreEnvelopeContract.ROAM_GOAL_PREFIX.length()))
                .addValue("url", url)
                .addValue("snapshot", snapshotJson(frozenRules(goal, url, loginStateName)));
        Long runId = jdbc.queryForObject("""
                INSERT INTO tp_roam_run
                        (project_id, explore_session_id, target_text, start_url, rules_snapshot)
                VALUES (:projectId, :sessionId, :target, :url, CAST(:snapshot AS JSONB))
                RETURNING id""", params, Long.class);
        return runId == null ? -1L : runId;
    }

    /**
     * Normalize the goal text to exactly one dialect prefix. A blank goal is
     * refused with the field named and a sample sentence, so the operator
     * always knows what to type next (R63 three-element posture).
     */
    static String buildGoal(String targetText) {
        String text = targetText == null ? "" : targetText.strip();
        if (text.isEmpty()) {
            throw new ServiceException(
                    "探索测试未发起：目标描述为空。请用一句话写清这次要走通什么"
                            + "（如「走完下单流程并核对订单号出现」），目标越具体，漫游的路线与异常判定越准。",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("explore.roam.goal_missing");
        }
        return text.startsWith(ExploreEnvelopeContract.ROAM_GOAL_PREFIX)
                ? text
                : ExploreEnvelopeContract.ROAM_GOAL_PREFIX + text;
    }

    /** Freeze walk rules at dispatch time (budget keys win over shipped defaults). */
    private Map<String, Object> frozenRules(String goal, String startUrl, String loginStateName) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("goal", goal);
        snapshot.put("startUrl", startUrl);
        snapshot.put("maxPages", configReader.getInt(KEY_MAX_PAGES, SHIPPED_MAX_PAGES));
        snapshot.put("deadlineSeconds",
                configReader.getInt(KEY_DEADLINE_SECONDS, SHIPPED_DEADLINE_SECONDS));
        snapshot.put("allowProd", configReader.getBoolean(KEY_ALLOW_PROD, false));
        snapshot.put("denyHosts", prodBlacklistGuard.patterns());
        snapshot.put("loginStateName", loginStateName);
        return snapshot;
    }

    /**
     * JSONB columns bind as text: pgjdbc maps a raw java.util.Map parameter to
     * hstore, which the server has not installed. Serialize first, then let
     * {@code CAST(:snapshot AS JSONB)} do the typed write (same posture as the
     * survey dispatch ledger).
     */
    private String snapshotJson(Map<String, Object> rules) {
        try {
            return objectMapper.writeValueAsString(rules);
        } catch (Exception malformed) {
            return "{}";
        }
    }
}
