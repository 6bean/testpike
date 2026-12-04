package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixCombo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixSampleCandidate;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixSampleLlmRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixSampleProfile;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixSampleRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoMatrixSampleView;
import com.sixbean.testpike.core.appauto.api.dto.AppautoPlatformInfo;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoMatrixDeviceResolver;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoMatrixSampleService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoPlatformService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServiceMatrixSampleClient;
import com.sixbean.testpike.core.batch.domain.component.BatchQueueEstimateSupport;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import com.sixbean.testpike.core.script.api.dto.ScriptInfo;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;


@Service
public class AppautoMatrixSampleServiceImpl implements AppautoMatrixSampleService {

    /** Wording bundle of the matrix sampling result lines; no display sentence is composed here. */
    private static final String BUNDLE = "locales.appauto-matrix-sample";

    private static final int STATUS_PASS = 3;

    private final AppautoConfigReader configReader;
    private final AppautoEngineService engineService;
    private final AppautoPlatformService platformService;
    private final AppautoMatrixDeviceResolver deviceResolver;
    private final AiServiceMatrixSampleClient sampleClient;
    private final BatchQueueEstimateSupport queueEstimateSupport;
    private final AppAutoDispatchSupport dispatchSupport;
    private final ScriptService scriptService;
    private final JdbcTemplate jdbcTemplate;

    public AppautoMatrixSampleServiceImpl(AppautoConfigReader configReader,
                                          AppautoEngineService engineService,
                                          AppautoPlatformService platformService,
                                          AppautoMatrixDeviceResolver deviceResolver,
                                          AiServiceMatrixSampleClient sampleClient,
                                          BatchQueueEstimateSupport queueEstimateSupport,
                                          AppAutoDispatchSupport dispatchSupport,
                                          ScriptService scriptService,
                                          JdbcTemplate jdbcTemplate) {
        this.configReader = configReader;
        this.engineService = engineService;
        this.platformService = platformService;
        this.deviceResolver = deviceResolver;
        this.sampleClient = sampleClient;
        this.queueEstimateSupport = queueEstimateSupport;
        this.dispatchSupport = dispatchSupport;
        this.scriptService = scriptService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public AppautoMatrixSampleView recommend(AppautoMatrixSampleRequest request) {
        if (!configReader.matrixSampleEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.matrixSample",
                    AppautoConfigReader.KEY_MATRIX_SAMPLE), BizErrorCode.FORBIDDEN);
        }
        if (request == null || request.projectId() == null) {
            throw new ServiceException("Matrix sampling is missing the project id (it anchors the"
                    + " candidate profile and cost ownership) - start the recommendation from the"
                    + " \"Case details\" page of a specific project", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.projectRequired");
        }
        if (request.caseId() == null) {
            throw new ServiceException("Matrix sampling is missing the case id (candidate options are"
                    + " expanded from the app.* steps of that case) - open a case in the \"Case details\""
                    + " page and start the matrix recommendation panel there", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.caseRequired");
        }
        Map<String, Object> caseRow = loadCase(request.projectId(), request.caseId());
        String target = String.valueOf(caseRow.get("automation_target"));
        if (!"app".equals(target) && !"mp".equals(target)) {
            throw new ServiceException("Case \"" + caseRow.get("title") + "\" is missing an App or"
                    + " mini-program automation target, so matrix sampling has no candidate context -"
                    + " choose an automation target in the \"Case details\" page first",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.targetRequired", String.valueOf(caseRow.get("title")));
        }
        List<Map<String, Object>> appSteps = requireAppSteps(request.caseId());

        int fanoutMax = configReader.matrixFanoutMax();
        int topN = resolveTopN(request.topN(), fanoutMax);

        List<AppautoMatrixSampleCandidate> candidates = enumerateCandidates(request.projectId());
        topN = Math.min(topN, Math.max(candidates.size(), 1));
        AppautoMatrixSampleProfile profile = buildProfile(request.projectId(), candidates);

        Map<String, Object> answer = sampleClient.sample(new AppautoMatrixSampleLlmRequest(
                request.projectId(), request.caseId(), candidates, profile, topN));
        List<AppautoMatrixCombo> recommendations =
                requireRecommendations(answer, candidates, topN, appSteps.size());

        return new AppautoMatrixSampleView(recommendations,
                coverageMessage(candidates, profile), costMessage(recommendations, profile),
                answer.get("summary") == null ? "" : String.valueOf(answer.get("summary")));
    }

    private Map<String, Object> loadCase(long projectId, long caseId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, title, automation_target FROM tp_test_case
                WHERE id = ? AND project_id = ? AND deleted = 0
                """, caseId, projectId);
        if (rows.isEmpty()) {
            throw new ServiceException("Case not found or outside the current project; cross-project"
                    + " sampling is refused - switch to the project that owns the case and start again"
                    + " from the \"Case details\" page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.notFound");
        }
        return rows.get(0);
    }

    private List<Map<String, Object>> requireAppSteps(long caseId) {
        ScriptInfo script = scriptService.getByCaseId(caseId);
        List<Map<String, Object>> steps = script == null ? List.of()
                : dispatchSupport.extractAppSteps(script.actionJson());
        if (steps.isEmpty()) {
            throw new ServiceException("Case is missing app.* action steps, so matrix sampling has no"
                    + " candidate context - add App steps in the \"Case details\" page first"
                    + " (valid examples: app.launch, app.tap)", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.stepsRequired");
        }
        return steps;
    }

    private int resolveTopN(Integer topN, int fanoutMax) {
        if (topN == null) {
            return fanoutMax;
        }
        if (topN <= 0) {
            throw new ServiceException("Matrix sampling top-N must be a positive integer (how many"
                    + " combos you want the model to recommend) - change it to a positive integer"
                    + " (example: 5)", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.topNInvalid");
        }
        if (topN > fanoutMax) {
            throw new ServiceException("Matrix sampling top-N " + topN + " exceeds the per-case fan-out"
                    + " cap " + fanoutMax + " (config key appauto.matrix-fanout-max can be raised while"
                    + " running) - select a smaller count, or raise appauto.matrix-fanout-max in the"
                    + " \"System settings\" page", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.matrix.err.topNAboveFanout",
                            String.valueOf(topN), String.valueOf(fanoutMax));
        }
        return topN;
    }

    private List<AppautoMatrixSampleCandidate> enumerateCandidates(long projectId) {
        List<AppautoPlatformInfo> platforms = platformService.listPlatforms(false);
        Map<String, Set<String>> kindsByPlatform = new LinkedHashMap<>();
        for (AppautoPlatformInfo p : platforms) {
            kindsByPlatform.put(norm(p.code()), new LinkedHashSet<>(upperAll(p.deviceKindCodes())));
        }
        List<AppautoMatrixSampleCandidate> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (AppautoEngineInfo engine : engineService.listEngines(false)) {
            if (engine.status() != 1) {
                continue;
            }
            Set<String> engineKinds = new LinkedHashSet<>(upperAll(engine.deviceKindCodes()));
            for (String platformCode : upperAll(engine.platformCodes())) {
                Set<String> platformKinds = kindsByPlatform.get(platformCode);
                if (platformKinds == null) {
                    continue;
                }
                for (String kind : platformKinds) {
                    if (!engineKinds.contains(kind)) {
                        continue;
                    }
                    String key = engine.code().toUpperCase(Locale.ROOT) + "|" + platformCode + "|" + kind;
                    if (!seen.add(key)) {
                        continue;
                    }
                    out.add(new AppautoMatrixSampleCandidate(
                            norm(engine.code()), platformCode, kind,
                            deviceResolver.resolve(projectId, kind, 0, null, platformCode) != null));
                }
            }
        }
        return List.copyOf(out);
    }

    private AppautoMatrixSampleProfile buildProfile(long projectId,
                                                    List<AppautoMatrixSampleCandidate> candidates) {
        int installedAxes = Integer.parseInt(String.valueOf(jdbcTemplate.queryForObject("""
                SELECT count(DISTINCT (model, COALESCE(os_version, '__unset__')))
                FROM tp_appauto_device
                WHERE project_id = ? AND model IS NOT NULL AND trim(model) <> ''
                """, Long.class, projectId)));
        Map<String, Double> passRate = engineRecentPassRate(projectId);
        return new AppautoMatrixSampleProfile(candidates.size(), installedAxes, passRate,
                queueEstimateSupport.minutesPerTask(), configReader.matrixFanoutMax());
    }

    private Map<String, Double> engineRecentPassRate(long projectId) {
        int windowDays = configReader.supportWindowDays();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT action_json, status FROM tp_exec_task
                WHERE task_type = 6 AND project_id = ? AND status IN (3, 4, 5)
                  AND COALESCE(finished_at, started_at, created_at)
                      >= now() - make_interval(days => ?::int)
                """, projectId, windowDays);
        Map<String, long[]> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String code = dispatchSupport.envelopeEngineCode((String) row.get("action_json"));
            if (code == null || code.isBlank()) {
                continue;
            }
            long[] c = counts.computeIfAbsent(code.trim().toUpperCase(Locale.ROOT), k -> new long[2]);
            c[0]++;
            if (((Number) row.get("status")).intValue() == STATUS_PASS) {
                c[1]++;
            }
        }
        Map<String, Double> rate = new LinkedHashMap<>();
        for (Map.Entry<String, long[]> e : counts.entrySet()) {
            rate.put(e.getKey(), Math.round((double) e.getValue()[1] / e.getValue()[0] * 10000.0) / 100.0);
        }
        return rate;
    }

    private List<AppautoMatrixCombo> requireRecommendations(Map<String, Object> answer,
                                                            List<AppautoMatrixSampleCandidate> candidates,
                                                            int topN, int appStepCount) {
        Object node = answer == null ? null : answer.get("recommendations");
        if (!(node instanceof List<?> list)) {
            throw new ServiceException("Model returned no recommendation list (the answer has no"
                    + " recommendations array) - this recommendation is not used; retry later in the"
                    + " \"Case details\" page", BizErrorCode.AI_FORMAT_ERROR)
                    .withMessageKey("appauto.matrix.err.recommendationsMissing");
        }
        Set<String> face = new LinkedHashSet<>();
        for (AppautoMatrixSampleCandidate c : candidates) {
            face.add(c.engineCode() + "|" + c.platformCode() + "|" + c.deviceKindCode());
        }
        List<AppautoMatrixCombo> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> row)) {
                continue;
            }
            AppautoMatrixCombo combo = new AppautoMatrixCombo(
                    norm(str(row.get("engineCode"))), norm(str(row.get("platformCode"))),
                    norm(str(row.get("deviceKindCode"))), null);
            String key = combo.engineCode() + "|" + combo.platformCode() + "|" + combo.deviceKindCode();
            if (combo.engineCode() == null || combo.platformCode() == null
                    || combo.deviceKindCode() == null || !face.contains(key) || !seen.add(key)) {
                continue;
            }
            out.add(combo);
            if (out.size() >= topN) {
                break;
            }
        }
        if (out.isEmpty() && !list.isEmpty()) {
            throw new ServiceException("Every combo the model recommended falls outside the"
                    + " dispatchable candidates (hallucinated combos are rejected) - this recommendation"
                    + " is not used; pick combos manually in the \"Case details\" page or retry later",
                    BizErrorCode.AI_FORMAT_ERROR)
                    .withMessageKey("appauto.matrix.err.hallucinated");
        }
        return List.copyOf(out);
    }

    private String coverageMessage(List<AppautoMatrixSampleCandidate> candidates,
                                   AppautoMatrixSampleProfile profile) {
        long addressable = candidates.stream().filter(AppautoMatrixSampleCandidate::addressable).count();
        String passRate = profile.engineRecentPassRate().isEmpty()
                ? text("coverage.rateMissing")
                : text("coverage.ratePercent", String.valueOf(profile.engineRecentPassRate()));
        return text("coverage.message", String.valueOf(candidates.size()), String.valueOf(addressable),
                String.valueOf(profile.installedModelAxes()),
                String.valueOf(configReader.supportWindowDays()), passRate);
    }

    private String costMessage(List<AppautoMatrixCombo> recommendations,
                               AppautoMatrixSampleProfile profile) {
        long ahead = queueEstimateSupport.pendingAheadCount(null);
        long capacity = Math.max(queueEstimateSupport.idleCapacity(), 1);
        long queueMinutes = queueEstimateSupport.estimateMinutes(ahead, capacity);
        return text("cost.message", String.valueOf(recommendations.size()),
                String.valueOf(profile.minutesPerTask()),
                String.valueOf(recommendations.size() * (long) profile.minutesPerTask()),
                String.valueOf(ahead), String.valueOf(queueMinutes));
    }

    private static String text(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(BUNDLE).getString(key);
        return args.length == 0 ? pattern : new MessageFormat(pattern).format(args);
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String norm(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static List<String> upperAll(List<String> values) {
        return values == null ? List.of() : values.stream().map(AppautoMatrixSampleServiceImpl::norm)
                .filter(v -> v != null && !v.isEmpty()).toList();
    }
}
