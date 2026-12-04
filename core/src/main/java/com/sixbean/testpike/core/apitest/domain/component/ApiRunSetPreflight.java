package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecutorService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Launch preflight for a collection run: the four preconditions that decide
 * whether the ledger can ever make progress are checked before any row is
 * written, so an unmet precondition refuses by name instead of opening a
 * ledger whose hops sit at pending with no visible cause.
 *
 * <p>Gates, in order: an environment profile is selected; that profile carries
 * a target domain (the executor derives its host whitelist from it); every
 * {@code {{VAR:key}}} reference is produced by an earlier hop or seeded in the
 * collection variable pool; at least one executor is online inside the
 * heartbeat window. Each refusal names the offending value and the on-screen
 * entry that repairs it (single wording source: ApiRunRefusals).
 *
 * <p>No dispatch, no envelope and no second variable parser here: the plan
 * grammar stays ApiRunSetPlanSupport, the executor liveness check stays
 * ExecutorService (single sources per R40).
 */
@Component
public class ApiRunSetPreflight {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ExecutorService executorService;
    private final ApiTemplateVariableGate templateVariableGate;

    public ApiRunSetPreflight(NamedParameterJdbcTemplate namedJdbc,
                              ExecutorService executorService,
                              ApiTemplateVariableGate templateVariableGate) {
        this.namedJdbc = namedJdbc;
        this.executorService = executorService;
        this.templateVariableGate = templateVariableGate;
    }

    public void requireLaunchable(Long envId, List<ApiRequestInfo> requests,
                                  ApiRunSetPlanSupport.RunSetPlan plan, String initialVarsJson) {
        EnvProfile env = requireEnvironment(envId);
        requireTargetDomain(env);
        requireSourcedVariables(requests, plan, initialVarsJson);
        requireTemplateBindings(env, requests, plan);
        if (!executorService.hasOnlineExecutor()) {
            throw refuse(ApiRunRefusals.runSetNoOnlineExecutor());
        }
    }

    /**
     * Every pinned step's {{ENV:}} / {{DATA:}} references must resolve against the
     * selected profile's parameter map and its idle data pool. Checked here so an
     * unlaunchable ledger is never opened; the judgement itself is
     * ApiTemplateVariableGate (one grammar, one wording source with the save gate).
     */
    private void requireTemplateBindings(EnvProfile env, List<ApiRequestInfo> requests,
                                         ApiRunSetPlanSupport.RunSetPlan plan) {
        Map<Long, ApiRequestInfo> byId = new HashMap<>();
        for (ApiRequestInfo request : requests) {
            byId.put(request.id(), request);
        }
        for (ApiRunSetPlanSupport.PinnedStep step : plan.steps()) {
            ApiRequestInfo request = byId.get(step.requestId());
            if (request == null) {
                // A pinned step whose row vanished is refused by the plan support
                // downstream; the gate stays out of that judgement.
                continue;
            }
            templateVariableGate.requireResolvable(env.projectId(), env.id(), env.configJson(),
                    ApiTemplateVariableGate.textsOf(request.urlPath(), request.headersJson(),
                            request.bodyText(), request.authJson()),
                    "本次集合运行的第 " + step.seqNo() + " 跳「" // no-cjk-keep: user-facing message
                            + (request.name() == null ? "" : request.name()) + "」"); // no-cjk-keep: user-facing message
        }
    }

    private EnvProfile requireEnvironment(Long envId) {
        if (envId == null) {
            throw refuse(ApiRunRefusals.runSetEnvNotSelected());
        }
        List<EnvProfile> rows = namedJdbc.query(
                "SELECT id, project_id AS projectId, name, base_url AS baseUrl, "
                        + "config_json::text AS configJson FROM tp_project_env WHERE id = :id",
                new MapSqlParameterSource("id", envId),
                (rs, n) -> new EnvProfile(rs.getLong("id"), rs.getLong("projectId"),
                        rs.getString("name"), rs.getString("baseUrl"),
                        rs.getString("configJson")));
        // The guard earlier proved same-project ownership; a missing row here means
        // the profile was removed between the two reads — refuse with the same entry.
        if (rows.isEmpty()) {
            throw refuse(ApiRunRefusals.runSetEnvNotSelected());
        }
        return rows.get(0);
    }

    private void requireTargetDomain(EnvProfile env) {
        if (env.baseUrl() == null || env.baseUrl().isBlank()) {
            throw refuse(ApiRunRefusals.runSetEnvWhitelistEmpty(env.name()));
        }
    }

    private void requireSourcedVariables(List<ApiRequestInfo> requests,
                                         ApiRunSetPlanSupport.RunSetPlan plan,
                                         String initialVarsJson) {
        JsonNode pool = ApiRequestSnapshotSupport.readJson(initialVarsJson, "{}");
        List<ApiRunSetPlanSupport.PinnedStep> steps = plan.steps();
        for (int i = 0; i < steps.size(); i++) {
            ApiRunSetPlanSupport.PinnedStep step = steps.get(i);
            List<String> missing = new ArrayList<>();
            for (String key : step.references()) {
                if (!producedEarlier(steps, i, key) && !pool.has(key)) {
                    missing.add(key);
                }
            }
            if (!missing.isEmpty()) {
                String name = i < requests.size() ? requests.get(i).name() : "";
                throw refuse(ApiRunRefusals.runSetVariableWithoutSource(
                        step.seqNo(), name, missing.get(0)));
            }
        }
    }

    /** Same backward scan the preview uses: the nearest earlier producer wins. */
    private static boolean producedEarlier(List<ApiRunSetPlanSupport.PinnedStep> steps,
                                           int consumerIndex, String key) {
        for (int j = consumerIndex - 1; j >= 0; j--) {
            if (steps.get(j).extracts().contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static ServiceException refuse(String message) {
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR);
    }

    private record EnvProfile(long id, long projectId, String name, String baseUrl,
                              String configJson) {
    }
}
