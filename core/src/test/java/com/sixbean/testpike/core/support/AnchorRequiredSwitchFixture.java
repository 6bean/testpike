package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.document.domain.service.impl.DocumentExtractionServiceImpl;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Single-source fixture for the evidence-anchor gate switch (R40): every
 * test family that toggles the switch writes the same factory-seeded row
 * through this helper, so the key, the owner column and the on-screen
 * description literal never exist twice. The row itself is factory baseline
 * - the fixture only ever restores or flips its value (R37: shipped baseline
 * tables are never truncated).
 */
public final class AnchorRequiredSwitchFixture {

    /** Same literal as the factory seed row: a fixture write must never
     *  rewrite the shipped description into a second on-screen variant. */
    public static final String SHIPPED_DESCRIPTION =
            "证据锚齐全开关（默认开）。开启时，证据摘录回指不到原文块的需求点不会入库，"
                    + "拦截条数会在提取过程详情中点名；关闭后所有需求点照常入库。保存即生效，无需重启";

    private AnchorRequiredSwitchFixture() {
    }

    /** Service write path via the shared config fixture: the in-memory
     *  config cache syncs only through the write side, never raw SQL. */
    public static void set(JdbcTemplate jdbcTemplate, ConfigService configService, String value) {
        SysConfigSwitchFixture.upsert(jdbcTemplate, configService,
                DocumentExtractionServiceImpl.KEY_ANCHOR_REQUIRED, value,
                "系统", "string", SHIPPED_DESCRIPTION);
    }
}
