package com.sixbean.testpike.core.tags.domain.service.impl;

import com.sixbean.testpike.common.report.CaliberQuery;
import com.sixbean.testpike.common.report.CaliberService;
import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkBucket;
import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkCoverage;
import com.sixbean.testpike.core.tags.api.dto.TagInfo;
import com.sixbean.testpike.core.tags.domain.service.ComplianceFrameworkCoverageService;
import com.sixbean.testpike.core.tags.domain.service.TagService;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Assembles the compliance framework read column from two registered calibers.
 *
 * <p>The counting SQL stays in the caliber registry so report snapshots, the
 * report center and this read column share one definition. The entry list is
 * the shipped vocabulary from {@code TagService.listCompliance()}, which keeps
 * the legend identical wherever the column is rendered; entries with no links
 * are reported as zero and the untagged remainder stays in its own bucket.
 */
@Service
public class ComplianceFrameworkCoverageServiceImpl implements ComplianceFrameworkCoverageService {

    private static final String CODE_FRAMEWORK_DIST = "compliance-framework-dist";
    private static final String CODE_TAG_COVERAGE = "compliance-tag-coverage";

    private final NamedParameterJdbcTemplate named;
    private final TagService tagService;

    public ComplianceFrameworkCoverageServiceImpl(NamedParameterJdbcTemplate named, TagService tagService) {
        this.named = named;
        this.tagService = tagService;
    }

    @Override
    public ComplianceFrameworkCoverage coverage(Long projectId) {
        Map<String, Long> perEntry = new LinkedHashMap<>();
        long[] untagged = {0L};
        CaliberQuery dist = CaliberService.resolve(CODE_FRAMEWORK_DIST, scopeParams(CODE_FRAMEWORK_DIST, projectId));
        named.query(dist.sql(), dist.params(), rs -> {
            String label = rs.getString("value");
            long count = Long.parseLong(rs.getString("extra"));
            if (label == null) {
                untagged[0] = count;
            } else {
                perEntry.merge(label, count, Long::sum);
            }
        });
        long[] tagged = {0L};
        long[] total = {0L};
        CaliberQuery rate = CaliberService.resolve(CODE_TAG_COVERAGE, scopeParams(CODE_TAG_COVERAGE, projectId));
        named.query(rate.sql(), rate.params(), rs -> {
            tagged[0] = rs.getLong("tagged_cases");
            total[0] = rs.getLong("total_cases");
        });
        return new ComplianceFrameworkCoverage(tagged[0], untagged[0],
                total[0] == 0L ? 0.0 : Math.round((double) tagged[0] / total[0] * 1000) / 1000.0,
                entries(perEntry));
    }

    /**
     * Vocabulary order first (zero-filled), then any linked name the shipped
     * vocabulary does not know yet, so a link is never dropped from the column.
     */
    private List<ComplianceFrameworkBucket> entries(Map<String, Long> perEntry) {
        List<ComplianceFrameworkBucket> entries = new ArrayList<>();
        List<String> known = new ArrayList<>();
        for (TagInfo entry : tagService.listCompliance()) {
            known.add(entry.name());
            entries.add(new ComplianceFrameworkBucket(entry.id(), entry.name(),
                    perEntry.getOrDefault(entry.name(), 0L)));
        }
        for (Map.Entry<String, Long> leftover : perEntry.entrySet()) {
            if (!known.contains(leftover.getKey())) {
                entries.add(new ComplianceFrameworkBucket(0L, leftover.getKey(), leftover.getValue()));
            }
        }
        return List.copyOf(entries);
    }

    /** Only the parameters each caliber declares, so the registry check stays strict. */
    private Map<String, Object> scopeParams(String code, Long projectId) {
        Map<String, Object> params = new HashMap<>();
        for (String p : CaliberService.require(code).namedParams()) {
            params.put(p, "projectId".equals(p) ? projectId : null);
        }
        return params;
    }
}
