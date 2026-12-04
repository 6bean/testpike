package com.sixbean.testpike.common.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared stateful-scenario declaration kernel . One place
 * owns the machine shape — the save chain uses it to refuse broken machines
 * with plain words, the traffic plane later reads the same declared state set
 * to validate runtime advances (red line: no second dialect between the planes).
 * <p>Shape (frozen here): a JSON object with
 * <ul>
 * <li>{@code states} — non-empty array of state labels (first = default
 * initial when {@code initial} is absent);</li>
 * <li>{@code initial} — optional, must be one of {@code states};</li>
 * <li>{@code scope} — optional lane spectrum {@code session} (default) /
 * {@code role} / {@code global}; the X-TP-Mock-Session lane stays
 * session-level by default with role-level optional per the M-c ruling;</li>
 * <li>{@code transitions} — optional array of {@code {from,to}} pairs, both
 * endpoints must be declared states (documentation for the editor graph;
 * firing rules bind states through stub rows).</li>
 * </ul>
 * State labels are conservative tokens (letters/digits/underscore/hyphen/dot,
 * first alphanumeric, 1..80) because they travel inside Redis keys and the
 * inspector text — no whitespace surprises.
 */
@Component
public class MockScenarioRules {

    /** Lane spectra fixed by the M-c ruling: session default, role optional, global escape. */
    public static final List<String> SCOPES = List.of("session", "role", "global");

    /** Conservative state-label shape: it is spliced into Redis keys and traces. */
    private static final Pattern STATE_LABEL = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}");

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Parse + validate a declaration and return the declared state set in
     * declaration order. Everything illegal is a plain-word ServiceException
     * at the save chain (a machine that cannot be named cannot be trusted to
     * advance traffic).
     */
    public Set<String> declaredStates(String definitionJson) {
        JsonNode root;
        try {
            root = objectMapper.readTree(definitionJson == null ? "" : definitionJson.trim());
        } catch (Exception e) {
            throw new ServiceException("The scenario definition is not valid JSON, so it cannot be"
                    + " read as an object with a \"states\" array; open the scenario form on the"
                    + " Scenarios page, correct the JSON text and save again",
                    BizErrorCode.VALIDATION_ERROR);
        }
        return declaredStates(root);
    }

    /** Same validation over an already-parsed node (loader/traffic side reuses it). */
    public Set<String> declaredStates(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new ServiceException("The scenario definition must be a JSON object with the keys"
                    + " states / initial / scope / transitions; open the scenario form on the"
                    + " Scenarios page and save a well-formed object",
                    BizErrorCode.VALIDATION_ERROR);
        }
        JsonNode states = root.path("states");
        if (!states.isArray() || states.isEmpty()) {
            throw new ServiceException("The states field must be a non-empty JSON array — a machine"
                    + " without declared states cannot advance; add at least one state in the"
                    + " scenario form on the Scenarios page and save again",
                    BizErrorCode.VALIDATION_ERROR);
        }
        Set<String> declared = new LinkedHashSet<>();
        for (JsonNode s : states) {
            String label = s.isTextual() ? s.asText() : null;
            if (label == null || !STATE_LABEL.matcher(label).matches()) {
                throw new ServiceException("A state name may only contain letters, digits,"
                        + " underscore, hyphen and dot and must start with a letter or digit"
                        + " (it travels inside Redis keys and the inspector text): \""
                        + s.asText("?") + "\" does not match; rename it in the scenario form on"
                        + " the Scenarios page and save again",
                        BizErrorCode.VALIDATION_ERROR);
            }
            if (!declared.add(label)) {
                throw new ServiceException("The state \"" + label + "\" is declared twice in"
                        + " states; keep every state name unique in the scenario form on the"
                        + " Scenarios page and save again",
                        BizErrorCode.VALIDATION_ERROR);
            }
        }
        String initial = root.path("initial").asText(null);
        if (initial != null && !declared.contains(initial)) {
            throw new ServiceException("The initial state \"" + initial + "\" is not one of the"
                    + " declared states; pick a declared state as initial in the scenario form on"
                    + " the Scenarios page and save again",
                    BizErrorCode.VALIDATION_ERROR);
        }
        String scope = root.path("scope").asText(null);
        if (scope != null && !SCOPES.contains(scope)) {
            throw new ServiceException("The scope value \"" + scope + "\" is not supported;"
                    + " choose one of " + String.join(" / ", SCOPES)
                    + " in the scenario form on the Scenarios page and save again",
                    BizErrorCode.VALIDATION_ERROR);
        }
        JsonNode transitions = root.path("transitions");
        if (!transitions.isMissingNode() && !transitions.isNull()) {
            if (!transitions.isArray()) {
                throw new ServiceException("The transitions field must be a JSON array where every"
                        + " entry carries from and to; fix the scenario definition in the scenario"
                        + " form on the Scenarios page and save again",
                        BizErrorCode.VALIDATION_ERROR);
            }
            for (JsonNode t : transitions) {
                String from = t.path("from").asText(null);
                String to = t.path("to").asText(null);
                if (from == null || !declared.contains(from) || to == null || !declared.contains(to)) {
                    throw new ServiceException("The transition " + from + "->" + to
                            + " points to a state that is not declared; add the state to states or"
                            + " correct the endpoints in the scenario form on the Scenarios page"
                            + " and save again",
                            BizErrorCode.VALIDATION_ERROR);
                }
            }
        }
        return declared;
    }

    /**
     * Validate that a state label used by a stub row belongs to the machine.
     * The traffic plane writes advances through the same check, so an
     * undeclared state can never surface in Redis either — out-of-range
     * advances are refused and named in the ledger.
     */
    public void requireDeclared(Set<String> declared, String state, String scenarioName, String column) {
        if (state == null || state.isBlank()) {
            return; // absent column = fires in any state
        }
        if (!declared.contains(state)) {
            throw new ServiceException("The scenario \"" + scenarioName + "\" never declares"
                    + " the state \"" + state + "\" in its \"States\" list (this value was"
                    + " submitted as " + column + "); open the scenario form on the Scenarios"
                    + " page, add the state under \"States\" or pick a declared one, then save"
                    + " again", BizErrorCode.VALIDATION_ERROR);
        }
    }
}
