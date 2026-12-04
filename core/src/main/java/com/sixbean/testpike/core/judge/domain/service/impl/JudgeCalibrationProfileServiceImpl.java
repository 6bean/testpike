package com.sixbean.testpike.core.judge.domain.service.impl;

import com.sixbean.testpike.core.judge.api.dto.CalibrationGroupView;
import com.sixbean.testpike.core.judge.domain.component.CalibrationParams;
import com.sixbean.testpike.core.judge.domain.component.JudgeCalibrationConfig;
import com.sixbean.testpike.core.judge.domain.component.JudgeCalibrationStats;
import com.sixbean.testpike.core.judge.domain.component.JudgePreReviewConfig;
import com.sixbean.testpike.core.judge.domain.service.JudgeCalibrationProfileService;
import com.sixbean.testpike.core.judge.infrastructure.dataobject.CalibrationPairRow;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;


@Service
public class JudgeCalibrationProfileServiceImpl implements JudgeCalibrationProfileService {

    
    private static final String SELECT_PAIRS = """
            SELECT ru.rubric_name AS rubric_name, ru.rubric_domain AS rubric_domain,
                   ru.llm_config_id AS llm_config_id,
                   rv.org_score AS org_score, rv.new_score AS new_score
            FROM tp_judge_review rv
            JOIN tp_judge_run ru ON ru.id = rv.run_id
            WHERE rv.dimension IS NULL AND rv.org_score IS NOT NULL AND rv.new_score IS NOT NULL
            """;

    /**
     * Synthetic group name for intake pre-review vs first human verdict pairs.
     * Deliberately not a real rubric name, so any filtered lookup of a genuine
     * rubric family never mixes these pairs into the plan exit predicate.
     */
    static final String INTAKE_GROUP_NAME = "case-intake-pre-review";

    /**
     * Human verdict reflow for cases routed by the intake pre-review: one pair
     * per pre-reviewed case (route 1 = machine pass signal, route 2 = machine
     * not-pass signal) against its FIRST review log verdict. Derived purely by
     * reading the two existing write surfaces (pre_review_route written at
     * create, tp_review_log written at review) — no new table, no second write
     * path, and the kappa/rho below come from the same JudgeCalibrationStats
     * as run-level pairs (single algorithm).
     */
    private static final String SELECT_INTAKE_PAIRS = "SELECT '" + INTAKE_GROUP_NAME
            + "' AS rubric_name, :intakeDomain AS rubric_domain,"
            + " NULL::bigint AS llm_config_id,"
            + " CASE c.pre_review_route WHEN 1 THEN 100 ELSE 0 END AS org_score,"
            + " CASE WHEN v.action = '通过' THEN 100 ELSE 0 END AS new_score"
            + " FROM tp_test_case c"
            + " JOIN LATERAL (SELECT l.action FROM tp_review_log l"
            + " WHERE l.case_id = c.id ORDER BY l.id ASC LIMIT 1) v ON TRUE"
            + " WHERE c.pre_review_route IN (1, 2) AND c.deleted = 0";

    private final NamedParameterJdbcTemplate named;
    private final JudgeCalibrationConfig calibrationConfig;
    private final JudgePreReviewConfig preReviewConfig;

    public JudgeCalibrationProfileServiceImpl(NamedParameterJdbcTemplate named,
                                              JudgeCalibrationConfig calibrationConfig,
                                              JudgePreReviewConfig preReviewConfig) {
        this.named = named;
        this.calibrationConfig = calibrationConfig;
        this.preReviewConfig = preReviewConfig;
    }

    @Override
    public List<CalibrationGroupView> profile(String rubricName, String rubricDomain, Long llmConfigId) {
        CalibrationParams params = calibrationConfig.load();
        MapSqlParameterSource sqlParams = filterParams(rubricName, rubricDomain);
        sqlParams.addValue("intakeDomain", preReviewConfig.loadIntake().rubricDomain());
        List<CalibrationPairRow> rows = named.query(
                "SELECT p.* FROM (" + SELECT_PAIRS + " UNION ALL " + SELECT_INTAKE_PAIRS                        + ") p WHERE TRUE"
                        + filterSql(rubricName, rubricDomain)
                        + " ORDER BY p.rubric_name, p.llm_config_id NULLS FIRST, p.org_score DESC",
                sqlParams,
                new BeanPropertyRowMapper<>(CalibrationPairRow.class));

        Map<String, List<CalibrationPairRow>> groups = new TreeMap<>();
        for (CalibrationPairRow row : rows) {
            if (llmConfigId != null && !Objects.equals(llmConfigId, row.getLlmConfigId())) {
                continue;
            }
            groups.computeIfAbsent(groupKey(row), k -> new ArrayList<>()).add(row);
        }

        List<CalibrationGroupView> result = new ArrayList<>();
        groups.values().forEach(group -> result.add(toView(group, params)));
        result.sort(Comparator.comparing(CalibrationGroupView::qualified).reversed()
                .thenComparing(CalibrationGroupView::rubricName)
                .thenComparing(CalibrationGroupView::rubricDomain)
                .thenComparing(v -> v.llmConfigId() == null ? Long.MIN_VALUE : v.llmConfigId()));
        return result;
    }

    
    private String filterSql(String rubricName, String rubricDomain) {
        StringBuilder sql = new StringBuilder();
        if (rubricName != null && !rubricName.isBlank()) {
            sql.append(" AND p.rubric_name = :rubricName");
        }
        if (rubricDomain != null && !rubricDomain.isBlank()) {
            sql.append(" AND p.rubric_domain = :rubricDomain");
        }
        return sql.toString();
    }

    private MapSqlParameterSource filterParams(String rubricName, String rubricDomain) {
        MapSqlParameterSource source = new MapSqlParameterSource();
        if (rubricName != null && !rubricName.isBlank()) {
            source.addValue("rubricName", rubricName.trim());
        }
        if (rubricDomain != null && !rubricDomain.isBlank()) {
            source.addValue("rubricDomain", rubricDomain.trim());
        }
        return source;
    }

    private String groupKey(CalibrationPairRow row) {
        return row.getRubricName() + " " + row.getRubricDomain()
                + " " + (row.getLlmConfigId() == null ? "-" : row.getLlmConfigId());
    }

    private CalibrationGroupView toView(List<CalibrationPairRow> group, CalibrationParams params) {
        List<Integer> machine = group.stream().map(CalibrationPairRow::getOrgScore).toList();
        List<Integer> human = group.stream().map(CalibrationPairRow::getNewScore).toList();
        double kappa = JudgeCalibrationStats.cohenKappaPass(machine, human, params.passThreshold());
        double rho = JudgeCalibrationStats.spearman(machine, human);
        boolean qualified = group.size() >= params.bootstrapSamples()
                && !Double.isNaN(kappa) && kappa >= params.kappaThreshold();
        return new CalibrationGroupView(group.get(0).getRubricName(),
                group.get(0).getRubricDomain(), group.get(0).getLlmConfigId(),
                group.size(), kappa, rho, qualified, note(group.size(), kappa, params, qualified));
    }

    private String note(int pairCount, double kappa, CalibrationParams params, boolean qualified) {
        if (qualified) {
            return "一致率达标（κ=" + String.format("%.3f", kappa) + " ≥ " + params.kappaThreshold()
                    + "，配对 " + pairCount + " ≥ 基线 " + params.bootstrapSamples() + "）——裁判分可入准出谓词";
        }
        if (Double.isNaN(kappa)) {
            return "一致率未定义=判不了（改判配对 " + pairCount + " 不足以定论或双侧同档退化）——"
                    + "维持全量双裁判补样，禁按达标放行也禁按跌破升档误读";
        }
        if (pairCount < params.bootstrapSamples()) {
            return "基线未建（配对 " + pairCount + " / 需 " + params.bootstrapSamples()
                    + "；当前 κ=" + String.format("%.3f", kappa) + " 仅作观察）——全量双裁判建基线中";
        }
        return "一致率跌破（κ=" + String.format("%.3f", kappa) + " < 达标线 "
                + params.kappaThreshold() + "）——机器分与人工真值确实不一致，单裁判分降级为参考分";
    }
}
