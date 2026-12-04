package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Request envelope of one page survey: method, headers, body and login-state
 * binding judged in one place, so the survey door, the try-it door and the
 * executor channel share a single contract instead of three parsers.
 * <p>Rules held here:
 * <ul>
 *   <li>Method whitelist GET/POST/PUT/PATCH/DELETE; blank falls back to GET,
 *       anything else is refused naming the submitted value.</li>
 *   <li>Headers: count ceiling from {@code element.survey.request-headers-max}
 *       (install key, default 30). Values of session-carrying header names are
 *       masked in every stored copy; the single masking judgment lives here.</li>
 *   <li>Body: a JSON document and form fields are mutually exclusive; the JSON
 *       document must parse; UTF-8 byte ceiling from
 *       {@code element.survey.request-body-max-bytes} (default 262144).</li>
 *   <li>Auth: {@code none} or {@code login-state}; login-state requires a
 *       state name, because the ledger row that gets bound is addressed by
 *       name (tp_login_state.state_name), not by an internal id.</li>
 * </ul>
 * <p>Every refusal names the submitted value, the ceiling or choice set and
 * the install key or page where it can be changed — the caller never has to
 * guess why a request was turned down.
 */
@Component
public class SurveyRequestEnvelope {

    /** Install key: UTF-8 byte ceiling of the request body. */
    public static final String BODY_MAX_BYTES_KEY = "element.survey.request-body-max-bytes";

    /** Factory default of {@link #BODY_MAX_BYTES_KEY}. */
    public static final long BODY_MAX_BYTES_DEFAULT = 262144L;

    /** Install key: maximum number of request headers. */
    public static final String HEADERS_MAX_KEY = "element.survey.request-headers-max";

    /** Factory default of {@link #HEADERS_MAX_KEY}. */
    public static final long HEADERS_MAX_DEFAULT = 30L;

    /** No login-state binding. */
    public static final String AUTH_MODE_NONE = "none";

    /** Login-state binding; the state name travels with the request. */
    public static final String AUTH_MODE_LOGIN_STATE = SurveyRequestSnapshot.AUTH_MODE_LOGIN_STATE;

    /** Replacement text for every secret value in stored copies. */
    public static final String MASK = "***";

    /** Default method when the caller declares none. */
    public static final String METHOD_GET = "GET";

    private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

    /**
     * Whether one declared verb belongs to the survey request family. The
     * envelope judge and the run-time probe read this single set, so a verb
     * added for the form cannot silently stay unprobeable.
     */
    public static boolean supportsMethod(String method) {
        return method != null && METHODS.contains(method.strip().toUpperCase(Locale.ROOT));
    }

    /** Menu-order label of the same family, for refusal wording. */
    public static String methodLabels() {
        return "GET, POST, PUT, PATCH, DELETE";
    }


    /**
     * Normalized header names (lowercase, separators stripped) whose value
     * carries a session or key secret: authorization / cookie / api-key form
     * headers. Payload field secrets are a different surface judged by the
     * login recipe contract; these two sets never merge.
     */
    private static final Set<String> SENSITIVE_HEADERS = Set.of(
            "authorization", "proxyauthorization", "cookie", "setcookie",
            "xapikey", "apikey", "xauthtoken", "authtoken", "accesstoken",
            "refreshtoken", "privatekey", "secret");

    /** Nested object fields whose values are masked inside a JSON body. */
    private static final Set<String> SENSITIVE_BODY_FIELDS = Set.of(
            "password", "passwd", "pass", "passcode", "pincode", "secret", "secretkey",
            "token", "accesstoken", "refreshtoken", "authtoken", "apikey", "accesskey",
            "privatekey", "credential", "authorization", "cookie");

    private final SystemConfigReader configReader;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SurveyRequestEnvelope(SystemConfigReader configReader) {
        this.configReader = configReader;
    }

    /**
     * Judge one submitted request and return its immutable snapshot.
     *
     * @param method        HTTP method; blank means GET
     * @param headers       request headers; null means none
     * @param bodyJson      JSON document body; null or blank means none
     * @param formFields    form body; null or empty means none, never together with bodyJson
     * @param authMode      {@code none} or {@code login-state}; blank means none
     * @param loginStateName captured login-state name; required for login-state mode
     * @return immutable snapshot carrying the submitted values plus the masked JSON
     * @throws ServiceException 40001 naming the offending value and where to change it
     */
    public SurveyRequestSnapshot build(String method, Map<String, String> headers, String bodyJson,
                                       Map<String, String> formFields, String authMode,
                                       String loginStateName) {
        String resolvedMethod = resolveMethod(method);
        Map<String, String> resolvedHeaders = headers == null ? Map.of() : headers;
        long headersMax = configReader.getPositiveLong(HEADERS_MAX_KEY, HEADERS_MAX_DEFAULT);
        if (resolvedHeaders.size() > headersMax) {
            throw new ServiceException("Request carries " + resolvedHeaders.size()
                    + " headers, above the ceiling of " + headersMax
                    + "; reduce them or set a higher install key " + HEADERS_MAX_KEY
                    + " under System settings and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.headers_too_many",
                            resolvedHeaders.size(), headersMax, HEADERS_MAX_KEY);
        }

        boolean hasJson = hasText(bodyJson);
        boolean hasForm = formFields != null && !formFields.isEmpty();
        if (hasJson && hasForm) {
            throw new ServiceException("A request body is either a JSON document or form fields,"
                    + " not both; choose one of them in the survey form and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.body_ambiguous");
        }

        JsonNode maskedBody = null;
        Map<String, String> resolvedForm = formFields == null ? Map.of() : formFields;
        Map<String, String> maskedForm = null;
        long bodyBytes = 0L;
        if (hasJson) {
            maskedBody = parseAndMask(bodyJson);
            bodyBytes = bodyJson.strip().getBytes(StandardCharsets.UTF_8).length;
        } else if (hasForm) {
            maskedForm = maskForm(resolvedForm);
            bodyBytes = writeJson(maskedForm).getBytes(StandardCharsets.UTF_8).length;
        }
        long bodyMax = configReader.getPositiveLong(BODY_MAX_BYTES_KEY, BODY_MAX_BYTES_DEFAULT);
        if (bodyBytes > bodyMax) {
            throw new ServiceException("Request body is " + bodyBytes
                    + " bytes, above the ceiling of " + bodyMax
                    + "; trim it or set a higher install key " + BODY_MAX_BYTES_KEY
                    + " under System settings and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.body_too_large", bodyBytes, bodyMax, BODY_MAX_BYTES_KEY);
        }

        String resolvedAuth = resolveAuthMode(authMode);
        String resolvedStateName = hasText(loginStateName) ? loginStateName.strip() : null;
        if (AUTH_MODE_LOGIN_STATE.equals(resolvedAuth) && resolvedStateName == null) {
            throw new ServiceException("Login-state mode needs a captured state name;"
                    + " choose one in the login states list under Web elements and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.login_state_required");
        }
        if (AUTH_MODE_NONE.equals(resolvedAuth)) {
            resolvedStateName = null;
        }

        Map<String, String> maskedHeaders = new LinkedHashMap<>();
        resolvedHeaders.forEach((name, value) -> maskedHeaders.put(name,
                isSensitiveHeader(name) ? MASK : value));
        ObjectNode root = objectMapper.createObjectNode();
        root.put("method", resolvedMethod);
        root.set("headers", objectMapper.valueToTree(maskedHeaders));
        if (maskedBody != null) {
            root.set("body", maskedBody);
        } else if (maskedForm != null) {
            root.set("form", objectMapper.valueToTree(maskedForm));
        }
        ObjectNode auth = root.putObject("auth");
        auth.put("mode", resolvedAuth);
        if (resolvedStateName != null) {
            auth.put("loginStateName", resolvedStateName);
        }

        return new SurveyRequestSnapshot(resolvedMethod, resolvedHeaders,
                hasJson ? bodyJson.strip() : null, hasForm ? resolvedForm : null,
                resolvedAuth, resolvedStateName, writeJson(root));
    }

    private String resolveMethod(String method) {
        if (!hasText(method)) {
            return METHOD_GET;
        }
        String upper = method.strip().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(upper)) {
            throw new ServiceException("Request method \"" + method.strip()
                    + "\" is not supported; choose one of GET, POST, PUT, PATCH, DELETE"
                    + " in the survey form and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.method_unsupported", method.strip());
        }
        return upper;
    }

    private String resolveAuthMode(String authMode) {
        if (!hasText(authMode)) {
            return AUTH_MODE_NONE;
        }
        String lower = authMode.strip().toLowerCase(Locale.ROOT);
        if (!AUTH_MODE_NONE.equals(lower) && !AUTH_MODE_LOGIN_STATE.equals(lower)) {
            throw new ServiceException("Auth mode \"" + authMode.strip()
                    + "\" is not supported; choose none or login-state in the survey form and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.auth_mode_invalid", authMode.strip());
        }
        return lower;
    }

    private JsonNode parseAndMask(String bodyJson) {
        JsonNode node;
        try {
            node = objectMapper.readTree(bodyJson);
        } catch (Exception malformed) {
            throw new ServiceException("Request body is not valid JSON; check the syntax"
                    + " in the survey form and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.body_invalid");
        }
        if (node == null || node.isMissingNode()) {
            throw new ServiceException("Request body is empty after parsing;"
                    + " enter a JSON document in the body field or remove the body in the survey form.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.body_invalid");
        }
        return maskNode(node);
    }

    private JsonNode maskNode(JsonNode node) {
        if (node.isObject()) {
            ObjectNode copy = objectMapper.createObjectNode();
            node.fields().forEachRemaining(field -> {
                if (isSensitiveBodyField(field.getKey())) {
                    copy.put(field.getKey(), MASK);
                } else {
                    copy.set(field.getKey(), maskNode(field.getValue()));
                }
            });
            return copy;
        }
        if (node.isArray()) {
            var copy = objectMapper.createArrayNode();
            node.forEach(item -> copy.add(maskNode(item)));
            return copy;
        }
        return node;
    }

    private Map<String, String> maskForm(Map<String, String> formFields) {
        Map<String, String> masked = new LinkedHashMap<>();
        formFields.forEach((name, value) -> masked.put(name,
                isSensitiveBodyField(name) ? MASK : value));
        return masked;
    }

    private boolean isSensitiveHeader(String name) {
        return name != null && SENSITIVE_HEADERS.contains(normalize(name));
    }

    private boolean isSensitiveBodyField(String name) {
        return name != null && SENSITIVE_BODY_FIELDS.contains(normalize(name));
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new ServiceException("Request envelope could not be serialized;"
                    + " check the header names in the survey form and submit again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.body_invalid");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
