package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.appauto.api.dto.AppautoUpgradeWindowView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.service.AppautoUpgradeWindowService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Service
public class AppautoUpgradeWindowServiceImpl implements AppautoUpgradeWindowService {

    
    private static final int LOOKBACK_DAYS = 7;
    private static final String BUNDLE = "locales.appauto-upgrade-window";

    private final AppautoConfigReader configReader;
    private final JdbcTemplate jdbcTemplate;

    public AppautoUpgradeWindowServiceImpl(AppautoConfigReader configReader,
                                           JdbcTemplate jdbcTemplate) {
        this.configReader = configReader;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<AppautoUpgradeWindowView> recommend() {
        if (!configReader.upgradeWindowEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.upgradeWindow",
                    AppautoConfigReader.KEY_UPGRADE_WINDOW), BizErrorCode.FORBIDDEN);
        }
        Integer running = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_upgrade_plan WHERE status IN ('RUNNING', 'PAUSED')
                """, Integer.class);
        if (running != null && running > 0) {
            List<String> busyPlans = jdbcTemplate.queryForList("""
                    SELECT concat('#', id) FROM tp_upgrade_plan
                    WHERE status IN ('RUNNING', 'PAUSED')
                    ORDER BY id LIMIT 5
                    """, String.class);
            String planList = String.join(", ", busyPlans)
                    + (running > busyPlans.size() ? ", ..." : "");
            throw new ServiceException("Cannot recommend an upgrade window yet: " + running
                    + " upgrade plan(s) are running or paused (" + planList + ") - open System"
                    + " management -> Upgrade center to check their progress, wait for them to"
                    + " finish or cancel them, then request a window again (System management - Upgrade center)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.upgrade.window.err.plansBusy", running, planList);
        }

        Map<Integer, Integer> busyByHour = busyCurve();
        int slots = configReader.upgradeWindowHours();
        int nodes = nodeCount();
        String canaryHint = canaryHint(nodes);
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.HOURS);

        List<AppautoUpgradeWindowView> out = new ArrayList<>();
        boolean picked = false;
        for (int h = 1; h <= slots; h++) {
            LocalDateTime slot = now.plusHours(h);
            int busy = busyByHour.getOrDefault(slot.getHour(), 0);
            boolean recommended = !picked && busy == 0;
            picked |= recommended;
            out.add(new AppautoUpgradeWindowView(slot, busy, recommended, canaryHint));
        }
        return List.copyOf(out);
    }

    
    private Map<Integer, Integer> busyCurve() {
        Map<Integer, Integer> busy = new HashMap<>();
        jdbcTemplate.query("""
                SELECT started_at, COALESCE(finished_at, CURRENT_TIMESTAMP) AS fin
                FROM tp_exec_batch
                WHERE started_at IS NOT NULL
                  AND started_at >= CURRENT_TIMESTAMP - (? || ' days')::interval
                """, rs -> {
            LocalDateTime from = rs.getTimestamp(1).toLocalDateTime();
            LocalDateTime to = rs.getTimestamp(2).toLocalDateTime();
            LocalDateTime cursor = from.truncatedTo(ChronoUnit.HOURS);
            while (cursor.isBefore(to)) {
                busy.merge(cursor.getHour(), 1, Integer::sum);
                cursor = cursor.plusHours(1);
            }
        }, LOOKBACK_DAYS);
        return busy;
    }

    
    private int nodeCount() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(DISTINCT node_id) FROM tp_cluster_component", Integer.class);
        return count == null ? 0 : count;
    }

 
    private String canaryHint(int nodes) {
        if (nodes <= 0) {
            return text("hint.noNodes");
        }
        if (nodes == 1) {
            return text("hint.singleNode");
        }
        return text("hint.canary", String.valueOf(Math.max(1, nodes / 3)));
    }

    private static String text(String key, Object... args) {
        return LocaleBundleText.text(BUNDLE, key, args);
    }
}
