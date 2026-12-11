package com.sixbean.testpike.core.mcp.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiEndpointCatalog;
import com.sixbean.testpike.core.token.domain.component.McpScopeRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Registration DSL validator: the door a capability row must pass before it lands.
 *
 * <p>Three questions every draft must answer, and each is answered against a source
 * that already knows the truth rather than against a copy:
 * <ul>
 *   <li>endpoint exists — asked of the live endpoint catalog ({@code METHOD /path} key),
 *       so a row cannot point at a route nobody serves;</li>
 *   <li>request schema is legal — a JSON document whose root is an object;</li>
 *   <li>scope is registered — asked of {@link McpScopeRule}, the same grammar the
 *       token write path enforces.</li>
 * </ul>
 *
 * <p>Violations are machine codes, not sentences: the caller decides where (and in
 * which language) a refusal is shown, so the validator stays free of display text.
 */
@Component
public class McpCapabilityDslValidator {

    static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_.]{1,63}$");
    static final Pattern PATH_PATTERN = Pattern.compile("^/internal/[A-Za-z0-9_\\-{}/.]{1,240}$");
    static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
    static final Set<String> CONFIRM_MODES = Set.of("none", "draft", "confirm");
    static final Set<String> STATUSES = Set.of("active", "deprecated", "draft");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Predicate<String> endpointPresence;

    @Autowired
    public McpCapabilityDslValidator(ApiEndpointCatalog catalog) {
        this(key -> catalog.find(key) != null);
    }

    /** Test seam: the endpoint side is a predicate, so the DSL rules can be proven without a boot. */
    McpCapabilityDslValidator(Predicate<String> endpointPresence) {
        this.endpointPresence = endpointPresence;
    }

    /** Validates one draft; the verdict lists every refused shape it found. */
    public McpCapabilityValidationResult validate(McpCapabilityDraft draft) {
        if (draft == null) {
            return new McpCapabilityValidationResult(false, List.of("draft_missing"));
        }
        List<String> violations = new ArrayList<>();
        if (draft.capabilityKey() == null || !KEY_PATTERN.matcher(draft.capabilityKey()).matches()) {
            violations.add("capability_key_invalid");
        }
        String method = draft.method() == null ? "" : draft.method().trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            violations.add("method_invalid");
        }
        String path = draft.path() == null ? "" : draft.path().trim();
        if (!PATH_PATTERN.matcher(path).matches()) {
            violations.add("path_malformed");
        } else if (!endpointPresence.test(method + " " + path)) {
            violations.add("path_not_registered");
        }
        if (!hasObjectRoot(draft.requestSchema())) {
            violations.add("schema_root_not_object");
        }
        if (!McpScopeRule.isLegalScope(draft.scope())) {
            violations.add("scope_not_registered");
        }
        if (draft.confirmMode() == null || !CONFIRM_MODES.contains(draft.confirmMode())) {
            violations.add("confirm_mode_invalid");
        }
        if (draft.status() == null || !STATUSES.contains(draft.status())) {
            violations.add("status_invalid");
        }
        if (draft.writeFlag() && !draft.idempotentRequired()) {
            violations.add("write_without_idempotency");
        }
        if (isBlank(draft.titleZh()) || isBlank(draft.titleEn())) {
            violations.add("title_missing");
        }
        return new McpCapabilityValidationResult(violations.isEmpty(), List.copyOf(violations));
    }

    private static boolean hasObjectRoot(String schema) {
        if (isBlank(schema)) {
            return false;
        }
        try {
            JsonNode root = JSON.readTree(schema);
            if (root == null || !root.isObject()) {
                return false;
            }
            JsonNode type = root.get("type");
            return type == null || "object".equals(type.asText());
        } catch (Exception parseFailure) {
            return false;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
