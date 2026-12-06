package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.MissingKeyCandidates;
import com.sixbean.testpike.common.util.StepVariableContract;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.IntegerConfigReader;
import com.sixbean.testpike.core.executor.domain.component.EnvVarsDecryptSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pre-dispatch gate for template variables: a request that carries
 * {@code {{ENV:key}}} or {@code {{DATA:key}}} references the selected
 * environment and its data pool cannot resolve is refused by name before the
 * envelope is built, instead of dispatching a literal placeholder the executor
 * would fail on with no visible cause.
 *
 * <p>Judgement lives in {@link StepVariableContract} (one grammar and one
 * wording source shared with the generation-time save gate); the key sets come
 * from the same readers the dispatch assembly uses —
 * {@link EnvVarsDecryptSupport#decryptParams} for the environment parameter map
 * and {@link ApiDataPoolReads} for the idle pool items. No second parser and no
 * second read path here.
 *
 * <p>A key-set read fault (cipher misconfigured, database hiccup) leaves the
 * check open with a logged trace: turning an infrastructure fault into
 * "everything is undefined" would refuse runs that are in fact runnable, and
 * the executor still fails closed by key name downstream.
 */
@Component
public class ApiTemplateVariableGate {

    private static final Logger log = LoggerFactory.getLogger(ApiTemplateVariableGate.class);

    private final NamedParameterJdbcTemplate namedJdbc;
    private final EnvVarsDecryptSupport envVarsDecryptSupport;
    private final ApiDataPoolReads dataPoolReads;
    private final ConfigCacheHolder configCacheHolder;

    public ApiTemplateVariableGate(NamedParameterJdbcTemplate namedJdbc,
                                   EnvVarsDecryptSupport envVarsDecryptSupport,
                                   ApiDataPoolReads dataPoolReads,
                                   ConfigCacheHolder configCacheHolder) {
        this.namedJdbc = namedJdbc;
        this.envVarsDecryptSupport = envVarsDecryptSupport;
        this.dataPoolReads = dataPoolReads;
        this.configCacheHolder = configCacheHolder;
    }

    /**
     * Single-run dispatch door: the run row names the request, environment and
     * project, so the gate resolves the key sets itself and refuses before the
     * envelope leaves for the executor queue.
     */
    public void requireDispatchable(long runId) {
        List<RunTexts> rows = namedJdbc.query("""
                SELECT c.project_id AS projectId, r.env_id AS envId, q.name AS requestName,
                       q.url_path AS urlPath, q.headers_json::text AS headersJson,
                       q.body_text AS bodyText, q.auth_json::text AS authJson,
                       e.config_json::text AS configJson
                FROM tp_apitest_run r
                JOIN tp_apitest_request q ON q.id = r.request_id
                JOIN tp_apitest_collection c ON c.id = q.collection_id
                LEFT JOIN tp_project_env e ON e.id = r.env_id
                WHERE r.id = :runId
                """, new MapSqlParameterSource("runId", runId),
                (rs, n) -> new RunTexts(rs.getLong("projectId"),
                        rs.getObject("envId") == null ? null : rs.getLong("envId"),
                        rs.getString("requestName"), rs.getString("urlPath"),
                        rs.getString("headersJson"), rs.getString("bodyText"),
                        rs.getString("authJson"), rs.getString("configJson")));
        if (rows.isEmpty()) {
            // A missing run is refused by name at the assembly point; the gate
            // stays silent so the two refusals never disagree.
            return;
        }
        RunTexts row = rows.get(0);
        requireResolvable(row.projectId(), row.envId(), row.configJson(),
                textsOf(row.urlPath(), row.headersJson(), row.bodyText(), row.authJson()),
                "本次运行的接口「" + nullToEmpty(row.requestName()) + "」");
    }

    /**
     * Collection-run door: every pinned step is checked before the ledger opens,
     * so an unresolvable reference stops the launch instead of parking a row at
     * pending. The location label names the hop and its interface.
     */
    public void requireResolvable(long projectId, Long envId, String configJson,
                                  List<String> texts, String location) {
        Set<String> envKeys;
        Set<String> dataKeys;
        try {
            envKeys = envVarsDecryptSupport.decryptParams(configJson).keySet();
            dataKeys = dataPoolReads.valuesOf(projectId, envId).keySet();
        } catch (RuntimeException e) {
            log.warn("Template key sets unavailable for project {} environment {} ({}); "
                    + "leaving the dispatch check open", projectId, envId, e.toString());
            return;
        }
        List<StepVariableContract.Violation> violations = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String text : texts) {
            for (StepVariableContract.Violation violation
                    : StepVariableContract.validate(text, envKeys, dataKeys)) {
                if (seen.add(violation.kind() + "|" + violation.key())) {
                    violations.add(violation);
                }
            }
        }
        if (violations.isEmpty()) {
            return;
        }
        StringBuilder detail = new StringBuilder();
        for (int i = 0; i < violations.size(); i++) {
            if (i > 0) {
                detail.append("；");
            }
            detail.append(violations.get(i).guidance());
        }
        // Candidate hint (same ranking and wording as the executor layer):
        // closest defined keys first, then the configuration entry path. The
        // refusal sentence in front of it stays byte-identical; cap 0 via the
        // hot key only silences the candidate list, never the refusal itself.
        int cap = Math.min(IntegerConfigReader.read(configCacheHolder, log,
                        MissingKeyCandidates.CONFIG_KEY_LIMIT,
                        MissingKeyCandidates.DEFAULT_LIMIT),
                MissingKeyCandidates.MAX_LIMIT_CEILING);
        String locale = MissingKeyCandidates.localeFrom(LocaleContextHolder.getLocale().toString());
        List<String> envMissing = new ArrayList<>();
        List<String> dataMissing = new ArrayList<>();
        for (StepVariableContract.Violation violation : violations) {
            if (violation.kind() == StepVariableContract.Kind.ENV) {
                envMissing.add(violation.key());
            } else if (violation.kind() == StepVariableContract.Kind.DATA) {
                dataMissing.add(violation.key());
            }
        }
        detail.append(MissingKeyCandidates.clause("env", envMissing, envKeys, cap, locale));
        detail.append(MissingKeyCandidates.clause("data", dataMissing, dataKeys, cap, locale));
        throw new ServiceException(ApiRunRefusals.templateVariableUnresolved(location,
                detail.toString()), BizErrorCode.VALIDATION_ERROR);
    }

    /** Every template-bearing field of one request, blank entries dropped. */
    public static List<String> textsOf(String urlPath, String headersJson, String bodyText,
                                       String authJson) {
        List<String> texts = new ArrayList<>(4);
        for (String value : new String[]{urlPath, headersJson, bodyText, authJson}) {
            if (value != null && !value.isBlank()) {
                texts.add(value);
            }
        }
        return texts;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private record RunTexts(long projectId, Long envId, String requestName, String urlPath,
                            String headersJson, String bodyText, String authJson,
                            String configJson) {
    }
}
