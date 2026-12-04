package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.common.util.UiActionContract;
import com.sixbean.testpike.core.appauto.api.dto.AppautoCaseFeatureProfile;
import com.sixbean.testpike.core.appauto.api.dto.AppautoUpgradeAdviceRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoUpgradeAdviceView;
import com.sixbean.testpike.core.appauto.api.dto.AppautoUpgradeAdvisorLlmRequest;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.service.AppautoUpgradeAdvisorService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServiceUpgradeAdvisorClient;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;


@Service
public class AppautoUpgradeAdvisorServiceImpl implements AppautoUpgradeAdvisorService {

    /** Wording bundle of the advisory result line; no display sentence is composed here. */
    private static final String BUNDLE = "locales.appauto-upgrade-advisor";

    private final AppautoConfigReader configReader;
    private final AiServiceUpgradeAdvisorClient advisorClient;
    private final AppAutoDispatchSupport dispatchSupport;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public AppautoUpgradeAdvisorServiceImpl(AppautoConfigReader configReader,
                                            AiServiceUpgradeAdvisorClient advisorClient,
                                            AppAutoDispatchSupport dispatchSupport,
                                            JdbcTemplate jdbcTemplate,
                                            ObjectMapper objectMapper) {
        this.configReader = configReader;
        this.advisorClient = advisorClient;
        this.dispatchSupport = dispatchSupport;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public AppautoUpgradeAdviceView advise(AppautoUpgradeAdviceRequest request) {
        if (!configReader.upgradeAdvisorEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.upgradeAdvisor",
                    AppautoConfigReader.KEY_UPGRADE_ADVISOR), BizErrorCode.FORBIDDEN);
        }
        if (request == null || request.projectId() == null) {
            throw new ServiceException("The upgrade advisory run is missing its project id (the case"
                    + " feature profile and its cost attribution hang off it) - select a project on the"
                    + " \"Upgrade center\" page and start the run again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.upgrade.advisor.err.projectRequired");
        }
        if (request.manifestVersion() == null || request.manifestVersion().isBlank()) {
            throw new ServiceException("The upgrade advisory run is missing its target release version -"
                    + " select the target version on the \"Upgrade center\" page and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.upgrade.advisor.err.versionRequired");
        }
        List<String> breakingChanges = requireManifestRow(request.manifestVersion().trim());
        AppautoCaseFeatureProfile profile = computeProfile(request.projectId());

        Map<String, Object> answer = advisorClient.advise(new AppautoUpgradeAdvisorLlmRequest(
                request.projectId(), request.manifestVersion().trim(), breakingChanges, profile));
        List<String> risks = requireRiskRows(answer);
        String summary = answer.get("summary") == null ? "" : String.valueOf(answer.get("summary"));
        return new AppautoUpgradeAdviceView(risks, summary, breakingChanges, profile,
                conclusion(profile));
    }

    
    private List<String> requireManifestRow(String version) {
        String json = jdbcTemplate.query(
                "SELECT breaking_changes::text FROM tp_release_manifest WHERE version = ?",
                rs -> rs.next() ? rs.getString(1) : null, version);
        if (json == null) {
            throw new ServiceException("Release manifest has no row for version \"" + version
                    + "\" - register that version's manifest (breaking changes included) on the"
                    + " \"Upgrade center\" page, then retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.upgrade.advisor.err.manifestMissing", version);
        }
        try {
            List<String> out = new ArrayList<>();
            JsonNode node = objectMapper.readTree(json);
            for (JsonNode item : node) {
                String text = item.isTextual() ? item.asText() : item.toString();
                if (!text.isBlank()) {
                    out.add(text);
                }
            }
            return List.copyOf(out);
        } catch (Exception e) {
            throw new ServiceException("The breaking-change field of manifest \"" + version
                    + "\" is not a valid JSON array - re-register that manifest on the"
                    + " \"Upgrade center\" page (field breakingChanges, format: a JSON string"
                    + " array) and retry", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.upgrade.advisor.err.manifestMalformed", version);
        }
    }

    
    private AppautoCaseFeatureProfile computeProfile(long projectId) {
        Map<String, Integer> verbCounts = new TreeMap<>();
        int[] scriptStats = countScriptFeatures(projectId, verbCounts);
        Map<String, Integer> engineUsage = countEngineUsage(projectId);
        Integer aiCases = jdbcTemplate.queryForObject("""
                SELECT count(DISTINCT case_id) FROM tp_appauto_ai_sample WHERE project_id = ?
                """, Integer.class, projectId);
        return new AppautoCaseFeatureProfile(scriptStats[0], Map.copyOf(verbCounts),
                Map.copyOf(engineUsage), aiCases == null ? 0 : aiCases, scriptStats[1]);
    }

    
    private int[] countScriptFeatures(long projectId, Map<String, Integer> verbCounts) {
        int scripts = 0;
        int webviewSteps = 0;
        List<String> actionJsons = jdbcTemplate.queryForList("""
                SELECT s.action_json::text FROM tp_script s
                JOIN tp_test_case c ON c.id = s.case_id
                WHERE c.project_id = ? AND c.deleted = 0
                """, String.class, projectId);
        for (String json : actionJsons) {
            scripts++;
            try {
                JsonNode steps = objectMapper.readTree(json).path("steps");
                if (!steps.isArray()) {
                    continue;
                }
                for (JsonNode step : steps) {
                    if (!step.isObject()) {
                        continue;
                    }
                    String action = step.path("action").asText("");
                    if (UiActionContract.isAppAction(action)) {
                        verbCounts.merge(action, 1, Integer::sum);
                    }
                    if (UiActionContract.stepRequestsWebview(
                            objectMapper.convertValue(step, Map.class))) {
                        webviewSteps++;
                    }
                }
            } catch (Exception e) {
            }
        }
        return new int[]{scripts, webviewSteps};
    }

    
    private Map<String, Integer> countEngineUsage(long projectId) {
        Map<String, Integer> usage = new LinkedHashMap<>();
        List<String> envelopes = jdbcTemplate.queryForList("""
                SELECT action_json FROM tp_exec_task
                WHERE project_id = ? AND task_type = 6 AND status IN (3, 4, 5)
                """, String.class, projectId);
        for (String envelope : envelopes) {
            String code = dispatchSupport.envelopeEngineCode(envelope);
            if (code != null && !code.isBlank()) {
                usage.merge(code.trim().toUpperCase(Locale.ROOT), 1, Integer::sum);
            }
        }
        return usage;
    }

    
    private List<String> requireRiskRows(Map<String, Object> answer) {
        Object node = answer == null ? null : answer.get("risks");
        if (!(node instanceof List<?> list)) {
            throw new ServiceException("The model returned no upgrade risk list (the answer carries no"
                    + " risks array) - this run is discarded, retry the advisory later on the"
                    + " \"Upgrade center\" page", BizErrorCode.AI_FORMAT_ERROR)
                    .withMessageKey("appauto.upgrade.advisor.err.risksMissing");
        }
        List<String> risks = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new ServiceException("The model returned a risk row that is not readable text -"
                        + " this run is discarded, retry on the \"Upgrade center\" page (ask for"
                        + " plain-text rows, one per line)", BizErrorCode.AI_FORMAT_ERROR)
                        .withMessageKey("appauto.upgrade.advisor.err.riskRowInvalid");
            }
            risks.add(text);
        }
        return List.copyOf(risks);
    }

 
    private String conclusion(AppautoCaseFeatureProfile profile) {
        int verbSteps = profile.verbCounts().values().stream().mapToInt(Integer::intValue).sum();
        return LocaleBundleText.text(BUNDLE, "conclusion.summary", profile.scriptCases(),
                verbSteps, profile.webviewSteps(), profile.engineUsage().size(),
                profile.aiSampleCases());
    }
}
