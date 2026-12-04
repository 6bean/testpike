package com.sixbean.testpike.core.apitest.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.util.ApiWsContract;
import com.sixbean.testpike.common.util.TlsPolicy;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunPreviewView;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ExecPolicyReader;
import com.sixbean.testpike.core.credential.domain.component.CredPlaceholderInjector;
import com.sixbean.testpike.core.executor.domain.component.EnvVarsDecryptSupport;
import com.sixbean.testpike.core.mock.api.dto.MockServingBinding;
import com.sixbean.testpike.core.mock.domain.component.MockServingBindingResolver;
import com.sixbean.testpike.core.project.domain.component.EnvTlsSupport;
import com.sixbean.testpike.core.session.api.dto.ExtraAuthRef;
import com.sixbean.testpike.core.session.domain.component.SessionStateSupport;
import com.sixbean.testpike.core.session.infrastructure.dataobject.LoginState;
import com.sixbean.testpike.core.spec.domain.component.ContractResponseSchemaLookup;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


@Component
public class ApiTestEnvelopeAssembler {

    /**
 * Run anchor row (everything the assembly pass reads in one round-trip).
 *
 * @param mockSpaceId mock space declared by the case this request was
 * promoted from (0/null = unbound; only a published
 * space turns into an envelope mock key)
 * @param collectionHeadersJson collection default headers as stored jsonb
 * text ('[]' = nothing to inherit; inheritance face)
 * @param collectionAuthJson collection default auth block as stored jsonb
 * text ('{}' = nothing to inherit)
 */
    private record RunAnchor(long projectId, Long envId, long requestId, long collectionId,
                             Long mockSpaceId, String collectionHeadersJson,
                             String collectionAuthJson, String source, String draftSnapshot) {
    }

    private final NamedParameterJdbcTemplate namedJdbc;
    private final EnvVarsDecryptSupport envVarsDecryptSupport;
    private final ApiDataPoolReads dataPoolReads;
    private final ApiVarPoolSupport apiVarPoolSupport;
    private final EnvTlsSupport envTlsSupport;
    private final ExecPolicyReader execPolicyReader;
    private final MockServingBindingResolver mockServingBindingResolver;
    private final CredPlaceholderInjector credPlaceholderInjector;
    private final ContractResponseSchemaLookup contractResponseSchemas;
    private final ApiEffectiveDefaultsResolver effectiveDefaults;
    private final SessionStateSupport sessionStateSupport;
    private final ObjectMapper objectMapper;

    public ApiTestEnvelopeAssembler(NamedParameterJdbcTemplate namedJdbc,
                                    EnvVarsDecryptSupport envVarsDecryptSupport,
                                    ApiDataPoolReads dataPoolReads,
                                    ApiVarPoolSupport apiVarPoolSupport,
                                    EnvTlsSupport envTlsSupport,
                                    ExecPolicyReader execPolicyReader,
                                    MockServingBindingResolver mockServingBindingResolver,
                                    CredPlaceholderInjector credPlaceholderInjector,
                                    ContractResponseSchemaLookup contractResponseSchemas,
                                    ApiEffectiveDefaultsResolver effectiveDefaults,
                                    SessionStateSupport sessionStateSupport,
                                    ObjectMapper objectMapper) {
        this.namedJdbc = namedJdbc;
        this.envVarsDecryptSupport = envVarsDecryptSupport;
        this.dataPoolReads = dataPoolReads;
        this.apiVarPoolSupport = apiVarPoolSupport;
        this.envTlsSupport = envTlsSupport;
        this.execPolicyReader = execPolicyReader;
        this.mockServingBindingResolver = mockServingBindingResolver;
        this.credPlaceholderInjector = credPlaceholderInjector;
        this.contractResponseSchemas = contractResponseSchemas;
        this.effectiveDefaults = effectiveDefaults;
        this.sessionStateSupport = sessionStateSupport;
        this.objectMapper = objectMapper;
    }

    /**
     * Idle data-pool values of this project + environment keyed by pool item name.
     * The read path is ApiDataPoolReads (one implementation shared with the
     * pre-dispatch template gate); a read failure degrades to an empty map so the
     * run is refused by the executor's named-key check instead of failing inside
     * assembly.
     */
    private Map<String, String> dataPoolVars(long projectId, Long envId) {
        return dataPoolReads.valuesOf(projectId, envId);
    }

    
    public DispatchPayload assemble(long runId) {
        List<RunAnchor> anchors = namedJdbc.query("""
                SELECT c.project_id AS projectId, r.env_id AS envId, r.request_id AS requestId,
                       c.id AS collectionId, tc.mock_space_id AS mockSpaceId,
                       c.headers_json::text AS collectionHeadersJson,
                       c.auth_json::text AS collectionAuthJson,
                       r.source AS source, r.draft_snapshot::text AS draftSnapshot
                FROM tp_apitest_run r
                JOIN tp_apitest_request q ON q.id = r.request_id
                JOIN tp_apitest_collection c ON c.id = q.collection_id
                LEFT JOIN tp_test_case tc ON tc.id = q.promoted_case_id AND tc.deleted = 0
                WHERE r.id = :runId
                """, new MapSqlParameterSource("runId", runId),
                (rs, n) -> new RunAnchor(rs.getLong("projectId"),
                        rs.getObject("envId") == null ? null : rs.getLong("envId"),
                        rs.getLong("requestId"), rs.getLong("collectionId"),
                        rs.getObject("mockSpaceId") == null ? null : rs.getLong("mockSpaceId"),
                        rs.getString("collectionHeadersJson"), rs.getString("collectionAuthJson"),
                        rs.getString("source"), rs.getString("draftSnapshot")));
        if (anchors.isEmpty() || anchors.get(0).envId() == null) {
            throw new IllegalStateException("运行记录缺失或未选择环境，无法装配派发信封 runId=" + runId);
        }
        RunAnchor anchor = anchors.get(0);
        // Draft runs carry the editor payload frozen at launch: the envelope is
        // assembled from that snapshot through the very same build path below, so
        // "preview equals what was sent" holds by construction and a later edit of
        // the saved definition never rewrites what this run actually sent.
        Map<String, Object> req = "draft".equalsIgnoreCase(anchor.source())
                ? draftSpec(anchor.draftSnapshot(), runId)
                : namedJdbc.queryForMap("""
                SELECT method, url_path AS urlPath, headers_json::text AS headersJson,
                       body_text AS bodyText, auth_json::text AS authJson,
                       assertions_json::text AS assertionsJson,
                       contract_endpoint_key AS contractEndpointKey,
                       precondition_json::text AS preconditionJson,
                       loop_json::text AS loopJson,
                       protocol
                FROM tp_apitest_request WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", anchor.requestId()));
        return buildEnvelope(anchor, req, runId);
    }

    /**
     * Preview of the request the editor's current form would send. Nothing is
     * persisted and nothing is queued: the draft goes through the very same
     * {@link #buildEnvelope} body dispatch uses, then the envelope is projected
     * onto the console's request trio (method, final URL, headers, body) with
     * credential-bearing values masked. Preview and dispatch therefore cannot
     * diverge — one assembly source, no second interpretation (R40).
     */
    public ApiRunPreviewView previewDraft(long requestId, Long envId, String draftJson) {
        RunAnchor anchor = draftAnchor(requestId, envId, draftJson);
        Map<String, Object> req = draftSpec(draftJson, requestId);
        return toPreview(buildEnvelope(anchor, req, requestId));
    }

    /**
     * Anchor for a preview: the request's project, collection defaults and mock
     * binding, read without a run row. An unknown request is refused by the same
     * name a run against it would carry. A missing environment only skips the
     * base-URL folding — the editor still sees the path, headers and body.
     */
    private RunAnchor draftAnchor(long requestId, Long envId, String draftJson) {
        List<RunAnchor> rows = namedJdbc.query("""
                SELECT c.project_id AS projectId, :envId AS envId, q.id AS requestId,
                       c.id AS collectionId, tc.mock_space_id AS mockSpaceId,
                       c.headers_json::text AS collectionHeadersJson,
                       c.auth_json::text AS collectionAuthJson
                FROM tp_apitest_request q
                JOIN tp_apitest_collection c ON c.id = q.collection_id
                LEFT JOIN tp_test_case tc ON tc.id = q.promoted_case_id AND tc.deleted = 0
                WHERE q.id = :requestId
                """, new MapSqlParameterSource()
                .addValue("requestId", requestId)
                .addValue("envId", envId),
                (rs, n) -> new RunAnchor(rs.getLong("projectId"),
                        rs.getObject("envId") == null ? null : rs.getLong("envId"),
                        rs.getLong("requestId"), rs.getLong("collectionId"),
                        rs.getObject("mockSpaceId") == null ? null : rs.getLong("mockSpaceId"),
                        rs.getString("collectionHeadersJson"), rs.getString("collectionAuthJson"),
                        "draft", draftJson));
        if (rows.isEmpty()) {
            throw new ServiceException(ApiRunRefusals.runRequestMissing(requestId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        return rows.get(0);
    }

    private DispatchPayload buildEnvelope(RunAnchor anchor, Map<String, Object> req, long runId) {
        Map<String, String> collectionPool = apiVarPoolSupport.decryptStored(
                namedJdbc.queryForObject("SELECT vars_json::text FROM tp_apitest_collection "
                        + "WHERE id = :id", new MapSqlParameterSource("id", anchor.collectionId()),
                        String.class));
        List<Map<String, Object>> globalRows = namedJdbc.queryForList(
                "SELECT var_key AS varKey, var_value AS varValue FROM tp_apitest_global_var "
                        + "WHERE project_id = :pid",
                new MapSqlParameterSource("pid", anchor.projectId()));
        Map<String, String> seed = new LinkedHashMap<>();
        for (Map<String, Object> row : globalRows) {
            seed.put(String.valueOf(row.get("varKey")), apiVarPoolSupport.decryptValue(
                    row.get("varValue") == null ? "" : String.valueOf(row.get("varValue"))));
        }
        seed.putAll(collectionPool);
        Map<String, Object> env = namedJdbc.queryForMap(
                "SELECT base_url AS baseUrl, config_json::text AS configJson "
                        + "FROM tp_project_env WHERE id = :id",
                new MapSqlParameterSource("id", anchor.envId()));

        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("kind", "api-test-run");
        envelope.put("runId", runId);
        envelope.put("method", String.valueOf(req.get("method")));
        envelope.put("urlPath", String.valueOf(req.get("urlPath")));
        // inheritance face: collection defaults merge under the request
        // rows here (dispatch single point) — headers per key case-insensitively
        // with the request winning same-name entries, so an empty collection
        // keeps the old envelope byte-identical.
        JsonNode requestHeaders = readJson(String.valueOf(req.get("headersJson")));
        envelope.set("headers", mergeHeaders(
                requestHeaders,
                readJson(anchor.collectionHeadersJson())));
        envelope.set("body", bodyNode(String.valueOf(req.get("bodyText"))));
        // Auth secret slots carry credential references (@cred/key whole-string or
        // embedded {{CRED:key}} inside signature templates) enforced by the save gate;
        // the vault real value is injected here at the single assembly point — the
        // executor never reverse-queries the vault (leftover literals would be sent
        // verbatim as tokens, the exact fake-green the mobile-side gate refuses).
        // Unknown/disabled keys fail closed by name (red line 4: verdicts carry zero
        // secret values); {{gen.*}}/{{ENV:}} template text passes through untouched.
        // : the block replaces as a whole — a request without its own auth
        // inherits the collection block, {"type":"none"} opts out explicitly and
        // never falls back (inheritance must have a visible off-switch).
        JsonNode effectiveAuth = resolveEffectiveAuth(
                readJson(String.valueOf(req.get("authJson"))),
                readJson(anchor.collectionAuthJson()));
        if (AuthFormContract.isSessionState(effectiveAuth)) {
            // Login-state block: the ledger material is translated at this same
            // dispatch point through SessionStateSupport (kind-aware cookie /
            // bearer folding plus the combined-session header list) and merged
            // into the envelope headers; an explicit request header of the same
            // name wins. The auth block itself is consumed here, so the executor
            // receives plain concrete headers and never re-derives the shape.
            applySessionState(anchor.projectId(), effectiveAuth,
                    (ObjectNode) envelope.get("headers"), requestHeaders);
            envelope.set("auth", objectMapper.createObjectNode());
        } else {
            Object authTree = objectMapper.convertValue(effectiveAuth, Object.class);
            envelope.set("auth", objectMapper.valueToTree(
                    credPlaceholderInjector.injectValue(anchor.projectId(), authTree)));
        }
        // Header rows are a caller-named surface, so a row value may itself carry a
        // credential reference (e.g. Authorization: Bearer {{CRED:key}} or an
        // @cred/key whole string). Resolve them at this same assembly point through
        // the single injector: a leftover literal would be refused by the executor's
        // leftover gate, and a literal sent verbatim would be the fake-green that
        // gate exists to stop. Header values without references round-trip verbatim
        // (including {{ENV:}} / {{gen.*}} template text, which belongs downstream).
        JsonNode mergedHeaders = envelope.path("headers");
        if (mergedHeaders.isObject() && !mergedHeaders.isEmpty()) {
            envelope.set("headers", objectMapper.valueToTree(credPlaceholderInjector.injectValue(
                    anchor.projectId(), objectMapper.convertValue(mergedHeaders, Object.class))));
        }
        envelope.set("assertions", readJson(String.valueOf(req.get("assertionsJson"))));
        // (contractSchemas trailing key): when the assertion group
        // carries a schema row in the contract dialect, pin that endpoint's
        // response schemas (newest contract snapshot, folded-key equality through
        // the spec-domain lookup — the executor never reverse-queries the DB).
        // Zero-drift: no contract-dialect row = no key, old envelope shape byte-
        // identical; an empty map emits no key either (the executor then fails
        // closed by name — an assertion without a schema must never pass silently).
        JsonNode assertionRows = envelope.path("assertions");
        if (hasContractDialectSchemaRow(assertionRows)) {
            Map<String, String> schemas = contractResponseSchemas.schemasForKey(
                    anchor.projectId(), (String) req.get("contractEndpointKey"));
            if (!schemas.isEmpty()) {
                envelope.set("contractSchemas", objectMapper.valueToTree(schemas));
            }
        }
        // orchestration keys: precondition/loop forms ride the envelope
        // so the executor decides run-vs-honest-skip and repeat policy. Empty {} =
        // no key emitted (old envelope shape stays byte-identical for legacy rows).
        putIfNotEmpty(envelope, "precondition", readJson(String.valueOf(req.get("preconditionJson"))));
        putIfNotEmpty(envelope, "loop", readJson(String.valueOf(req.get("loopJson"))));
        String baseUrl = env.get("baseUrl") == null ? "" : String.valueOf(env.get("baseUrl"));
        envelope.put("envBaseUrl", baseUrl);
        String configJson = env.get("configJson") == null ? null : String.valueOf(env.get("configJson"));
        envelope.set("envVars", objectMapper.valueToTree(
                envVarsDecryptSupport.decryptParams(configJson)));
        // Login-state consumption channel: a pool value may hold a vault reference
        // instead of a plaintext copy, so the secret lives in exactly one place.
        // Resolution happens at the same single dispatch point as the auth block,
        // through the same injector (no second parser) — the executor never
        // reverse-queries the vault and an unknown or disabled key fails closed by
        // name carrying zero secret value. Credential-free values ({{ENV:}},
        // {{gen.*}}, plain text) pass through verbatim, so a pool without references
        // keeps the dispatched envelope byte-identical.
        if (!seed.isEmpty()) {
            envelope.set("vars", objectMapper.valueToTree(
                    credPlaceholderInjector.injectValue(anchor.projectId(), seed)));
        }
        // Data-pool bindings: {{DATA:key}} references inside the request resolve
        // against the idle pool items of this project + environment. Values are
        // decrypted here at the single dispatch point (same cipher as the pool
        // API), so the executor only ever walks a plain map; absent bindings emit
        // no key and legacy envelopes stay byte-identical.
        Map<String, String> dataVars = dataPoolVars(anchor.projectId(), anchor.envId());
        if (!dataVars.isEmpty()) {
            envelope.set("dataVars", objectMapper.valueToTree(dataVars));
        }
        Map<String, Object> execPolicy = execPolicyReader.toClaimPayload();
        envelope.set("execPolicy", objectMapper.valueToTree(execPolicy));
        envelope.set("tlsPolicy", tlsNode(envTlsSupport.resolvePolicyFailSafe(configJson)));
        Object timeoutSeconds = execPolicy.get("timeoutSeconds");
        envelope.put("timeoutMs", (timeoutSeconds instanceof Number n ? n.intValue() : 10) * 1000);
        // 03 trailing key: a run whose promoted case declares a mock space that is
        // PUBLISHED gets mock={spaceKey, baseUrl, snapshotVersion}; unbound /
        // draft / retired / deleted-case bindings emit no key (old shape, zero
        // drift). The executor consumes it by rewriting the run's env_base —
        // the authoritative tp_project_env profile is never touched here.
        MockServingBinding binding = mockServingBindingResolver.resolve(anchor.mockSpaceId());
        if (binding != null) {
            ObjectNode mock = objectMapper.createObjectNode();
            mock.put("spaceKey", binding.spaceKey());
            mock.put("baseUrl", binding.baseUrl());
            mock.put("snapshotVersion", binding.snapshotVersion());
            envelope.set("mock", mock);
        }
        // part 2 (03 trailing key): the transport discriminator.
        // Only a ws row stamps protocol="ws" so the executor branches onto the
        // WebSocket consumption path; http, blank and any dirty legacy value
        // emit no key at all (old envelope shape stays byte-identical, the
        // executor's default HTTP branch is untouched — fail-safe toward the
        // transport that has always worked). Vocabulary reads through the
        // single-source ApiWsContract; the assembler never carries a second copy.
        String transport = ApiWsContract.normalize(
                req.get("protocol") == null ? null : String.valueOf(req.get("protocol")));
        if (ApiWsContract.isWs(transport)) {
            envelope.put("protocol", "ws");
        }
        try {
            return new DispatchPayload(anchor.projectId(), objectMapper.writeValueAsString(envelope));
        } catch (Exception e) {
            throw new IllegalStateException("api-test-run 信封序列化失败", e);
        }
    }

    /**
     * Project a dispatch envelope onto the console's request trio. Values are
     * already folded by the assembly pass (variables, credentials, login-state
     * material); this read face only substitutes the environment-variable
     * placeholders the server resolved, marks runtime-generated values, and
     * masks credential-bearing entries with the same vocabulary the executor
     * snapshot uses, so both faces stay comparable.
     */
    private ApiRunPreviewView toPreview(DispatchPayload payload) {
        JsonNode envelope;
        try {
            envelope = objectMapper.readTree(payload.envelopeJson());
        } catch (Exception e) {
            throw new IllegalStateException("api-test-run preview envelope could not be read", e);
        }
        ObjectNode request = objectMapper.createObjectNode();
        request.put("method", envelope.path("method").asText("").toUpperCase());
        request.put("url", foldText(finalUrl(envelope.path("envBaseUrl").asText(""),
                        envelope.path("urlPath").asText("")),
                envelope.path("envVars"), envelope.path("dataVars"), envelope.path("vars")));
        request.set("headers", maskedNode(envelope.path("headers"), envelope.path("envVars"),
                envelope.path("dataVars"), envelope.path("vars")));
        JsonNode body = envelope.path("body");
        if (!body.isMissingNode() && !body.isNull()) {
            request.set("body", maskedNode(body, envelope.path("envVars"),
                    envelope.path("dataVars"), envelope.path("vars")));
        }
        JsonNode assertions = maskedNode(envelope.path("assertions"), envelope.path("envVars"),
                envelope.path("dataVars"), envelope.path("vars"));
        return new ApiRunPreviewView(request.toString(), assertions.toString());
    }

    /** Final request URL the executor will call: absolute paths win over the base. */
    private String finalUrl(String baseUrl, String urlPath) {
        String path = urlPath == null ? "" : urlPath.trim();
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        String base = baseUrl == null ? "" : baseUrl.trim();
        if (base.isEmpty()) {
            return path;
        }
        String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        if (path.isEmpty()) {
            return trimmed;
        }
        return trimmed + (path.startsWith("/") ? path : "/" + path);
    }

    /**
     * Mask one request node: object keys that name a credential-bearing entry
     * (authorization / cookie / password / token / secret / api key family) are
     * collapsed to the masked marker at the entry level, text leaves get the
     * server-side placeholders folded, and phone-like digit runs stay partially
     * masked exactly as the executor snapshot does.
     */
    private JsonNode maskedNode(JsonNode node, JsonNode envVars, JsonNode dataVars, JsonNode vars) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return objectMapper.nullNode();
        }
        if (node.isObject()) {
            ObjectNode out = objectMapper.createObjectNode();
            java.util.Iterator<java.util.Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                java.util.Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode value = entry.getValue();
                boolean secret = isSensitiveKey(entry.getKey())
                        && value != null && !value.isNull();
                out.set(entry.getKey(), secret
                        ? objectMapper.getNodeFactory().textNode(MASKED_VALUE)
                        : maskedNode(value, envVars, dataVars, vars));
            }
            return out;
        }
        if (node.isArray()) {
            com.fasterxml.jackson.databind.node.ArrayNode out = objectMapper.createArrayNode();
            for (JsonNode item : node) {
                out.add(maskedNode(item, envVars, dataVars, vars));
            }
            return out;
        }
        if (node.isTextual()) {
            return objectMapper.getNodeFactory().textNode(
                    foldText(node.asText(), envVars, dataVars, vars));
        }
        return node;
    }

    private static final String MASKED_VALUE = "***MASKED***";

    /** Runtime-generated values cannot be predicted; the preview says so instead of guessing. */
    private static final String RUNTIME_VALUE = "***RUNTIME***";

    private static final java.util.List<String> SENSITIVE_KEY_TOKENS =
            java.util.List.of("authorization", "authenticate", "cookie", "password",
                    "token", "secret", "apikey");

    private static boolean isSensitiveKey(String key) {
        String normalized = key == null ? "" : key.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[_\\-\\s]", "");
        return SENSITIVE_KEY_TOKENS.stream().anyMatch(normalized::contains);
    }

    /**
     * Fold the placeholders the server already resolved into one text leaf:
     * environment variables, data-pool bindings and stored variables are known
     * here; generator placeholders are marked as runtime values so the preview
     * never presents a fabricated concrete string.
     */
    private String foldText(String raw, JsonNode envVars, JsonNode dataVars, JsonNode vars) {
        String out = foldMap(foldMap(foldMap(raw, "ENV:", envVars), "DATA:", dataVars), "", vars);
        if (out == null || out.isEmpty()) {
            return out;
        }
        out = out.replaceAll("\\{\\{gen\\.[^}]+\\}\\}", RUNTIME_VALUE);
        out = java.util.regex.Pattern.compile("\\d{11}").matcher(out)
                .replaceAll(m -> m.group().substring(0, 3) + "****" + m.group().substring(7));
        return out;
    }

    private String foldMap(String raw, String prefix, JsonNode map) {
        if (raw == null || raw.isEmpty() || map == null || !map.isObject()) {
            return raw;
        }
        String out = raw;
        java.util.Iterator<java.util.Map.Entry<String, JsonNode>> fields = map.fields();
        while (fields.hasNext()) {
            java.util.Map.Entry<String, JsonNode> entry = fields.next();
            String token = "{{" + prefix + entry.getKey() + "}}";
            out = out.replace(token, entry.getValue().asText(""));
        }
        return out;
    }

    
    public record DispatchPayload(long projectId, String envelopeJson) {
    }

    /**
     * Translate the frozen draft payload into the same row-shaped map the saved
     * request query returns, so both sources feed one assembly body (single source
     * R40: no second envelope builder for drafts, and the "what you see is what
     * gets sent" preview later reuses this exact translation).
     * <p>A draft without method/path is refused by name before any envelope is
     * built; a draft run whose frozen payload is missing (legacy row) is refused
     * the same way instead of dispatching an empty request.
     */
    private Map<String, Object> draftSpec(String draftJson, long runId) {
        if (draftJson == null || draftJson.isBlank()) {
            throw new ServiceException(ApiRunRefusals.draftPayloadMissing(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        JsonNode draft;
        try {
            draft = objectMapper.readTree(draftJson);
        } catch (Exception e) {
            draft = null;
        }
        if (draft == null || !draft.isObject()) {
            throw new ServiceException(ApiRunRefusals.draftPayloadMissing(runId),
                    BizErrorCode.VALIDATION_ERROR);
        }
        String method = draft.path("method").asText("").trim();
        String urlPath = draft.path("urlPath").asText("").trim();
        if (method.isEmpty() || urlPath.isEmpty()) {
            throw new ServiceException(ApiRunRefusals.draftIncomplete(runId, method, urlPath),
                    BizErrorCode.VALIDATION_ERROR);
        }
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("method", method);
        spec.put("urlPath", urlPath);
        spec.put("headersJson", jsonText(draft.get("headers"), "[]"));
        JsonNode body = draft.get("body");
        spec.put("bodyText", body == null || body.isNull() ? ""
                : body.isTextual() ? body.asText() : body.toString());
        spec.put("authJson", jsonText(draft.get("auth"), "{}"));
        requireJudgedAssertionRows(draft.get("assertions"), draft.path("protocol").asText(""), runId);
        spec.put("assertionsJson", jsonText(draft.get("assertions"), "[]"));
        spec.put("contractEndpointKey", draft.path("contractEndpointKey").asText(""));
        spec.put("preconditionJson", jsonText(draft.get("precondition"), "{}"));
        spec.put("loopJson", jsonText(draft.get("loop"), "{}"));
        spec.put("protocol", draft.path("protocol").asText(""));
        return spec;
    }

    /**
     * Draft assertion rows are judged rows, not free JSON: each one must parse
     * with the same row grammar the request form and the save gate use (single
     * source {@link ApiAssertionFormContract}). A row outside that grammar would
     * otherwise reach the executor and fail there as a bare parser error, so it
     * is refused here by position and field, before any envelope leaves.
     */
    private void requireJudgedAssertionRows(JsonNode rows, String protocol, long runId) {
        if (rows == null || rows.isNull()) {
            return;
        }
        if (!rows.isArray()) {
            throw new ServiceException(ApiRunRefusals.draftAssertionsNotRows(runId, rows.toString()),
                    BizErrorCode.VALIDATION_ERROR);
        }
        int position = 1;
        for (JsonNode row : rows) {
            String violation = ApiAssertionFormContract.rowViolation(row, protocol);
            if (violation != null) {
                throw new ServiceException(
                        ApiRunRefusals.draftAssertionRowIllegal(runId, position, violation),
                        BizErrorCode.VALIDATION_ERROR);
            }
            position++;
        }
    }

    /** Draft payload node as the stored jsonb text shape; absent = the neutral literal. */
    private static String jsonText(JsonNode node, String absent) {
        return node == null || node.isNull() ? absent : node.toString();
    }

    private JsonNode readJson(String raw) {
        try {
            return raw == null || raw.isBlank() ? objectMapper.createObjectNode()
                    : objectMapper.readTree(raw);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    /** Set an envelope key only when the node carries content ({}/null = absent). */
    private void putIfNotEmpty(ObjectNode envelope, String key, JsonNode node) {
        if (node != null && !node.isNull() && !node.isEmpty()) {
            envelope.set(key, node);
        }
    }

    /**
     * True when any assertion row is a schema assertion in the contract dialect
     * (via=contract; the no-via default is inline-only and needs no pinning).
     * Drives the contractSchemas trailing key so inline-only groups keep the old
     * envelope shape byte-for-byte.
     */
    private static boolean hasContractDialectSchemaRow(JsonNode rows) {
        if (!rows.isArray()) {
            return false;
        }
        for (JsonNode row : rows) {
            if ("schema".equals(row.path("type").asText(""))
                    && "contract".equals(row.path("via").asText(""))) {
                return true;
            }
        }
        return false;
    }

    
    private JsonNode bodyNode(String bodyText) {
        if (bodyText == null || bodyText.isBlank() || "null".equals(bodyText)) {
            return null;
        }
        try {
            return objectMapper.readTree(bodyText);
        } catch (Exception e) {
            return objectMapper.getNodeFactory().textNode(bodyText);
        }
    }

    /**
 * Merge request and collection header rows into the envelope object form
 * : delegated to {@link ApiEffectiveDefaultsResolver} — one verdict
 * for dispatch and the editor preview alike (red line 6, zero second copy).
 */
    private JsonNode mergeHeaders(JsonNode requestStored, JsonNode collectionStored) {
        return effectiveDefaults.mergedHeadersObject(requestStored, collectionStored);
    }

    /**
 * Resolve the effective auth block : the
 * resolver also reports provenance; the envelope only consumes the block.
 */
    private JsonNode resolveEffectiveAuth(JsonNode requestAuth, JsonNode collectionAuth) {
        return effectiveDefaults.resolveAuth(requestAuth, collectionAuth).block();
    }

    
    /**
     * Resolve one login-state selector into concrete request headers at the
     * dispatch assembly point. Material translation, kind folding and the
     * combined-session header list all come from SessionStateSupport (single
     * source, R40); an expired row is refused with the ledger remedy rather
     * than dispatched anonymous, and a request-defined header of the same name
     * always wins.
     */
    private void applySessionState(long projectId, JsonNode auth, ObjectNode headers, JsonNode requestHeaders) {
        String stateName = auth.path("state").asText("").trim();
        LoginState row = sessionStateSupport.resolve(projectId, stateName, null);
        if (row.getExpiresAt() != null && !row.getExpiresAt().isAfter(LocalDateTime.now())) {
            String expiredAt = row.getExpiresAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            throw new ServiceException(
                    "登录态「" + stateName + "」已于 " + expiredAt // no-cjk-keep: existing fallback sentence retained while the keyed channel renders the locale copy
                            + " 过期——请到「登录态账本」页找到该行点「编辑」重新采集并保存，"
                            + "或点「新建登录态」重新登记后回到本请求重跑。",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("apitest.run.login_state_expired", stateName, expiredAt);
        }
        String revealed = sessionStateSupport.revealStateValue(projectId, stateName);
        Map<String, String> replay = sessionStateSupport.vaultReplayHeaders(row.getKind(), stateName, revealed);
        Map<String, String> extras = sessionStateSupport.extraAuthHeaders(projectId, row.getKind(),
                ExtraAuthRef.readJson(row.getExtraAuthRefsJson()));
        JsonNode requestOwned = effectiveDefaults.mergedHeadersObject(
                requestHeaders, objectMapper.createObjectNode());
        putIfRequestAbsent(headers, requestOwned, replay);
        putIfRequestAbsent(headers, requestOwned, extras);
    }

    /** Session headers fill the envelope unless the request row defined that name. */
    private void putIfRequestAbsent(ObjectNode headers, JsonNode requestOwned, Map<String, String> session) {
        for (Map.Entry<String, String> entry : session.entrySet()) {
            boolean requestDefined = false;
            java.util.Iterator<String> names = requestOwned.fieldNames();
            while (names.hasNext()) {
                if (names.next().equalsIgnoreCase(entry.getKey())) {
                    requestDefined = true;
                    break;
                }
            }
            if (!requestDefined) {
                headers.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private ObjectNode tlsNode(TlsPolicy policy) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("mode", policy.mode().raw());
        if (policy.caPem() != null) {
            node.put("caPem", policy.caPem());
        }
        if (policy.hasClientCertPair()) {
            node.put("clientCertPem", policy.clientCertPem());
            node.put("clientKeyPem", policy.clientKeyPem());
        }
        return node;
    }
}
