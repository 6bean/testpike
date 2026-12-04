package com.sixbean.testpike.core.executor.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.api.dto.AssertionPerturbPolicy;
import com.sixbean.testpike.core.config.domain.component.ExecPolicyReader;
import com.sixbean.testpike.core.executor.api.dto.AssertionPerturbProbePlan;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskCreateInput;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Assertion-validity probe planner (mutation channel, replay orchestration
 * face): reads the api-test case scripts of one project, decides which
 * response perturbation can prove each assertion row actually pins the served
 * data, and dispatches one replay task per sampled row carrying exactly that
 * perturb spec. The executor applies the rewrite and relays one audit note
 * per spec; the verdict itself settles in the shared fidelity ledger through
 * AssertionValidityProbeLedgerWriteback — this class never books verdicts.
 * <p>Family mapping (fixed vocabulary, kept in sync with
 * executor/driver/api_perturb.py): a status assertion is probed by
 * status_tamper on {@code $.status}; a body assertion whose JsonPath starts
 * with {@code $} takes the expect-value shape — integer boundary_flip,
 * decimal precision_trunc, array array_clear, anything else field_null. The
 * allow-list closes families by downgrading the choice to field_null and,
 * when field_null is closed too, skipping the row.
 * <p>Dispatch stays behind the single door: every task goes through
 * ExecTaskService.create, so the production-environment refusal and the
 * domain blacklist guard are enforced there once and never
 * re-implemented here. A refusal folds into the skipped count and the round
 * continues — same honest posture as the flaky-probe sweeper.
 */
@Component
public class AssertionPerturbProbePlanner {

    private static final Logger log = LoggerFactory.getLogger(AssertionPerturbProbePlanner.class);

    private static final String KIND_API_TEST_RUN = "api-test-run";
    private static final String FAMILY_FIELD_NULL = "field_null";
    private static final String FAMILY_STATUS_TAMPER = "status_tamper";
    private static final String STATUS_PATH = "$.status";

    private final ExecPolicyReader execPolicyReader;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ExecTaskService execTaskService;

    public AssertionPerturbProbePlanner(ExecPolicyReader execPolicyReader,
                                        JdbcTemplate jdbcTemplate,
                                        ObjectMapper objectMapper,
                                        ExecTaskService execTaskService) {
        this.execPolicyReader = execPolicyReader;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.execTaskService = execTaskService;
    }

    /**
     * Plan and dispatch the probe replay tasks for one project.
     * Rows are enumerated in a deterministic order (case id, then assertion
     * index) and sampled with stride {@code round(100 / sampleRate)} over the
     * probeable rows only, so re-running with the same posture selects the
     * same rows and a rate of 100 probes every probeable row.
     */
    public AssertionPerturbProbePlan planForProject(long projectId) {
        AssertionPerturbPolicy policy = execPolicyReader.assertionPerturbPolicy();
        if (!policy.enabled() || policy.sampleRate() <= 0) {
            return new AssertionPerturbProbePlan(0, 0);
        }
        Long envId = resolveDispatchEnv(projectId);
        if (envId == null) {
            log.info("Assertion-perturb probes not dispatched (project {}): no execution "
                    + "environment yet — add one in the project env settings", projectId);
            return new AssertionPerturbProbePlan(0, 0);
        }
        int stride = Math.max(1, Math.round(100f / policy.sampleRate()));
        List<Map<String, Object>> scripts = jdbcTemplate.queryForList("""
                SELECT s.case_id AS case_id, s.schema_version AS schema_version,
                       s.action_json::text AS action_json
                FROM tp_script s JOIN tp_test_case c ON c.id = s.case_id
                WHERE c.deleted = 0 AND c.project_id = ? ORDER BY s.case_id
                """, projectId);
        int planned = 0;
        int skipped = 0;
        long ordinal = 0;
        for (Map<String, Object> script : scripts) {
            ObjectNode envelope = readApiEnvelope(script.get("action_json"));
            if (envelope == null) {
                continue; // foreign script shapes (web/mobile flows) are not mutation targets
            }
            long caseId = ((Number) script.get("case_id")).longValue();
            JsonNode assertions = envelope.path("assertions");
            for (int i = 0; i < assertions.size(); i++) {
                String[] probe = decideProbe(assertions.get(i), policy);
                if (probe == null) {
                    skipped++;
                    continue;
                }
                if (ordinal % stride != 0) {
                    ordinal++;
                    continue;
                }
                ordinal++;
                if (planned >= policy.batchMax()) {
                    skipped++;
                    continue;
                }
                if (dispatch(projectId, caseId, (String) script.get("schema_version"),
                        envelope, probe[0], probe[1], i, envId)) {
                    planned++;
                } else {
                    skipped++;
                }
            }
        }
        return new AssertionPerturbProbePlan(planned, skipped);
    }

    /**
     * Sweep entry: enumerate every project owning api-test-run scripts and
     * run one planning round per project, aggregating the counts. The enabled
     * switch, sample rate and batch ceiling are re-read inside each
     * per-project round, so flipping the kill switch mid-sweep stops the
     * remaining projects without waiting for the next cron tick. Projects
     * with only foreign script shapes never appear in the enumeration.
     */
    public AssertionPerturbProbePlan sweepAllProjects() {
        List<Long> projectIds = jdbcTemplate.queryForList("""
                SELECT DISTINCT c.project_id
                FROM tp_script s JOIN tp_test_case c ON c.id = s.case_id
                WHERE c.deleted = 0 AND s.action_json ->> 'kind' = 'api-test-run'
                ORDER BY c.project_id
                """, Long.class);
        int planned = 0;
        int skipped = 0;
        for (Long projectId : projectIds) {
            AssertionPerturbProbePlan one = planForProject(projectId);
            planned += one.planned();
            skipped += one.skipped();
        }
        return new AssertionPerturbProbePlan(planned, skipped);
    }

    /** Dev-type env first, then lowest env_type — mirrors the flaky-probe
     *  sweeper; the production guard and blacklist stay inside create(). */
    private Long resolveDispatchEnv(long projectId) {
        return jdbcTemplate.query("""
                SELECT id FROM tp_project_env WHERE project_id = ?
                ORDER BY (env_type = 1) DESC, env_type, id LIMIT 1
                """, rs -> rs.next() ? rs.getLong(1) : null, projectId);
    }

    /** Parsed api-test envelope, or null when the script is not one
     *  (foreign shape or unparsable JSON — never a hard failure here). */
    private ObjectNode readApiEnvelope(Object actionJson) {
        if (actionJson == null) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(String.valueOf(actionJson));
            if (root.isObject() && KIND_API_TEST_RUN.equals(root.path("kind").asText(""))) {
                return (ObjectNode) root;
            }
        } catch (Exception e) {
            log.debug("Assertion-perturb planner skipped an unparsable script envelope", e);
        }
        return null;
    }

    /** {family, path} for one assertion row, or null when the row cannot be
     *  probed under the current allow-list. */
    private String[] decideProbe(JsonNode row, AssertionPerturbPolicy policy) {
        String type = row.path("type").asText("");
        String family;
        String path;
        if ("status".equals(type)) {
            family = FAMILY_STATUS_TAMPER;
            path = STATUS_PATH;
        } else if ("body".equals(type)) {
            path = row.path("path").asText("");
            if (!path.startsWith("$")) {
                return null; // restricted JsonPath dialect only — the executor never guesses
            }
            JsonNode expect = row.path("expect");
            if (expect.isIntegralNumber()) {
                family = "boundary_flip";
            } else if (expect.isFloatingPointNumber()) {
                family = "precision_trunc";
            } else if (expect.isArray()) {
                family = "array_clear";
            } else {
                family = FAMILY_FIELD_NULL;
            }
        } else {
            return null;
        }
        if (!policy.familyAllowed(family)) {
            if (!policy.familyAllowed(FAMILY_FIELD_NULL)) {
                return null;
            }
            family = FAMILY_FIELD_NULL;
        }
        return new String[]{family, path};
    }

    /** Clone the envelope with a single-entry perturb spec (target keeps the
     *  assertion-row ordinal so the relayed note joins back) and send it
     *  through the single dispatch door. */
    private boolean dispatch(long projectId, long caseId, String schemaVersion,
                             ObjectNode envelope, String family, String path,
                             int target, long envId) {
        ObjectNode probeEnvelope = envelope.deepCopy();
        // Same bake as the api-test envelope assembler (single policy source):
        // the api worker fails closed without execPolicy (SSRF guard), and a
        // stored script envelope never carries the run-time policy.
        probeEnvelope.set("execPolicy",
                objectMapper.valueToTree(execPolicyReader.toClaimPayload()));
        ArrayNode perturb = probeEnvelope.putArray("perturb");
        ObjectNode spec = perturb.addObject();
        spec.put("family", family);
        spec.put("path", path);
        spec.put("target", target);
        try {
            // taskType 4 = api-test worker routing (executor picks the worker
            // purely by task_type; the default 1 would hand this envelope to
            // the browser worker, which fails "no executable steps" and the
            // replay request never reaches the target site).
            execTaskService.create(new ExecTaskCreateInput(projectId, caseId, schemaVersion,
                    objectMapper.writeValueAsString(probeEnvelope), envId, null, null, null, 4));
            return true;
        } catch (ServiceException e) {
            // Dispatch-door refusal (production env / blacklist): honest skip, the
            // round never dies — single enforcement point stays in create().
            log.warn("Assertion-perturb probe task refused by the dispatch door "
                    + "(case {} row {}): {}", caseId, target, e.getMessage());
            return false;
        } catch (Exception e) {
            log.warn("Assertion-perturb probe task dispatch failed (case {} row {})",
                    caseId, target, e);
            return false;
        }
    }
}
