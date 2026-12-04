package com.sixbean.testpike.core.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Per-run token-family scaffold for fixture suites (R40 single source).
 *
 * <p>It owns the mechanics two test-report suites used to repeat verbatim:
 * drawing a per-run code token (so the global unique-code rule can never
 * collide), sweeping a crashed round's leftover family rows before the
 * round opens (plan-child-first, via {@link SharedDbFixtureSweep}), and
 * sweeping the projects tracked during the round at teardown. Suites keep
 * their own wiring and delegate the lifecycle to one instance of this class.
 */
public final class TokenFamilyFixtureScaffold {

    private final JdbcTemplate jdbcTemplate;
    private final String familyPrefix;
    private final List<String> extraProjectTables;
    private final List<Long> projectIds = new ArrayList<>();
    private String token;

    public TokenFamilyFixtureScaffold(JdbcTemplate jdbcTemplate, String familyPrefix,
            List<String> extraProjectTables) {
        this.jdbcTemplate = jdbcTemplate;
        this.familyPrefix = familyPrefix;
        this.extraProjectTables = extraProjectTables;
    }

    /**
     * Draw the per-run token and clear a killed round's residue: the
     * family (absent from the shipped baseline) is swept plan-child-first
     * so its stale codes never block the next create.
     */
    public void open() {
        token = Long.toHexString(ThreadLocalRandom.current().nextLong(0x10000000L, 0xFFFFFFF0L));
        SharedDbFixtureSweep.plansTreeDown(jdbcTemplate, extraProjectTables, familyProjectIds());
    }

    /** Sweep every project this round tracked, then reset the tracker. */
    public void sweep() {
        SharedDbFixtureSweep.plansTreeDown(jdbcTemplate, extraProjectTables, projectIds);
        projectIds.clear();
    }

    /** Ids of leftover projects sharing this run's fixed code family. */
    public List<Long> familyProjectIds() {
        return jdbcTemplate.queryForList(
                "SELECT id FROM tp_project WHERE code LIKE ?", Long.class, familyPrefix + "%");
    }

    /** This run's coded name for the suffix; keeps multi-project tests distinct. */
    public String fam(String suffix) {
        return familyPrefix + token + suffix;
    }

    /** The tracked-id list to hand to ProjectFixtureRig create calls. */
    public List<Long> tracked() {
        return projectIds;
    }
}
