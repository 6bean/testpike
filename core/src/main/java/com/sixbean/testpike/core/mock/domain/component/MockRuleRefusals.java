package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.util.List;
import java.util.Map;

/**
 * Single-source refusal wording for the mock save gate (simulation space form
 * and simulation rule form) under the R63 smart-guidance contract. Every
 * user-reachable refusal raised while saving a space or a rule is phrased
 * here, so one L2 test can pin the three elements (offending value echoed,
 * on-screen repair entry quoted, action word for the next step) without
 * booting infrastructure, and so the same sentence never lives in two call
 * sites.
 *
 * <p>The quoted literals inside each sentence must match the shipped frontend
 * wording: the Mock Spaces page and its New Mock Space dialog (space name,
 * routing key, alias, rate limit, daily quota, chaos dial, base-path mode,
 * auth mode, miss-policy ladder), the Mock Docs page and its structured rule
 * form (rule name, method, path, path-match type, matcher block, response
 * block) and the Scenarios page with its New Scenario dialog. Keep them in
 * sync when the screens change.
 */
public final class MockRuleRefusals {

    /** Repair entry quoted for every field of the space dialog. */
    public static final String SPACE_ENTRY =
            "the \"New Mock Space\" dialog on the Mock Spaces page";

    /** Repair entry quoted for every field of the rule form. */
    public static final String RULE_ENTRY =
            "the \"New rule (structured)\" form on the Mock Docs page (for an"
                    + " existing rule click \"Edit\" on its row)";

    /** Repair entry quoted for scenario-level fields. */
    public static final String SCENARIO_ENTRY =
            "the \"New Scenario\" dialog on the Scenarios page";

    /**
     * Repair entry quoted for mock-space binding refusals raised by the
     * case/regression-suite save chains (the picker lives on those forms,
     * the published spaces themselves are listed on the space page).
     */
    public static final String BINDING_ENTRY = "the Mock Spaces page";

    /**
     * Locale keys for the field labels and repair entries consumed by the
     * generic gates below. The dictionary resolves them in the reader's
     * language, so a Chinese sentence never carries an English label.
     */
    public static final String SPACE_NAME_FIELD = "fields.mock.space_name";
    public static final String RULE_NAME_FIELD = "fields.mock.rule_name";
    public static final String SCENARIO_NAME_FIELD = "fields.mock.scenario_name";
    public static final String PATH_FIELD = "fields.mock.path";
    public static final String BASE_PATH_MODE_FIELD = "fields.mock.base_path_mode";
    public static final String AUTH_MODE_FIELD = "fields.mock.auth_mode";
    public static final String MISS_POLICY_FIELD = "fields.mock.miss_policy";
    public static final String METHOD_FIELD = "fields.mock.method";
    public static final String PATH_MATCH_TYPE_FIELD = "fields.mock.path_match_type";
    public static final String ORIGIN_FIELD = "fields.mock.origin";
    public static final String SPACE_ENTRY_KEY = "fields.entry.mock_spaces";
    public static final String RULE_ENTRY_KEY = "fields.entry.mock_rules";
    public static final String SCENARIO_ENTRY_KEY = "fields.entry.mock_scenarios";

    private MockRuleRefusals() {
    }

    public static ServiceException spaceKeyIllegal(String key) {
        String message = "The routing key (spaceKey) you entered as \"" + key + "\" breaks the"
                + " character rule - only lowercase letters, digits, underscore and hyphen"
                + " are allowed and it must start with a letter or digit (it becomes part"
                + " of the access path under /mocks/); open " + SPACE_ENTRY
                + ", change \"Routing key (spaceKey)\" to a value like order-api and submit"
                + " again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.space_key_illegal", key);
    }

    public static ServiceException spaceAliasIllegal(String alias) {
        String message = "The alias you entered as \"" + alias + "\" breaks the character rule (same"
                + " as the routing key: lowercase letters, digits, underscore, hyphen,"
                + " starting with a letter or digit); open " + SPACE_ENTRY
                + ", change \"Alias (optional)\" to a value like legacy-alias or clear the"
                + " field, then submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.space_alias_illegal", alias);
    }

    public static ServiceException rateLimitNotPositive(int rateLimitRps) {
        String message = "The rate limit you entered as " + rateLimitRps + " is not a positive"
                + " number, so it cannot serve as a per-second request cap; open "
                + SPACE_ENTRY + ", set \"Rate limit RPS (empty = default)\" to an integer"
                + " greater than 0 or clear it to fall back to the system default, then"
                + " submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.rate_limit_not_positive", rateLimitRps);
    }

    public static ServiceException dailyQuotaNotPositive(long quotaDaily) {
        String message = "The daily quota you entered as " + quotaDaily + " is not a positive"
                + " number, so it cannot serve as the allowed call volume per day; open "
                + SPACE_ENTRY + ", set \"Daily quota (empty = default)\" to an integer"
                + " greater than 0 or clear it to fall back to the system default, then"
                + " submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.daily_quota_not_positive", quotaDaily);
    }

    public static ServiceException chaosOutOfRange(int chaosPercent) {
        String message = "The chaos ratio you entered as " + chaosPercent + "% falls outside the"
                + " legal range 0-100, so proportional fault injection cannot interpret"
                + " it; open " + SPACE_ENTRY + ", set \"Chaos ratio (%)\" to an integer"
                + " between 0 and 100 (0 means no faults are injected) and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.chaos_out_of_range", chaosPercent);
    }

    public static ServiceException regexPathUncompilable(String pathPattern, String compilerReason) {
        String message = "With \"Path match type\" set to Regex match, the pattern \"" + pathPattern
                + "\" does not compile: " + compilerReason + "; open " + RULE_ENTRY
                + ", rewrite \"Path\" as a parseable regex (e.g. /orders/\\\\d+) and submit"
                + " again, or switch \"Path match type\" to \"Exact path\" before saving";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.regex_uncompilable", pathPattern, compilerReason);
    }

    public static ServiceException templateBracesUnpaired(String pathPattern) {
        String message = "The braces in the path \"" + pathPattern + "\" are unpaired, so the"
                + " template path cannot yield parameter names; open " + RULE_ENTRY
                + ", rewrite \"Path\" with paired braces (e.g."
                + " /orders/{orderId}/items/{itemId}) and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.braces_unpaired", pathPattern);
    }

    public static ServiceException scenarioNameTooLong(int actualLength) {
        String message = "The scenario name currently has " + actualLength + " characters, above the"
                + " 80-character limit, and neither the list nor the state-machine graph"
                + " can fit it; open " + SCENARIO_ENTRY + ", shorten \"Name\" to at most 80"
                + " characters (e.g. order lifecycle) and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.scenario.name_too_long", actualLength);
    }

    public static ServiceException matchersMustBeArray(String offendingValue) {
        String message = "The Matchers content \"" + offendingValue + "\" is not a JSON array;"
                + " matchers require one entry per row in array form; open " + RULE_ENTRY
                + ", write the matcher block as an array (e.g."
                + " [{\\\"field\\\":\\\"header.X-Trace\\\",\\\"op\\\":\\\"equals\\\","
                + "\\\"value\\\":\\\"t1\\\"}]) and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.matchers_not_array", offendingValue);
    }

    public static ServiceException responseMustBeObject(String offendingValue) {
        String message = "The Response content \"" + offendingValue + "\" is not a JSON object; the"
                + " response block needs keys such as status/headers/body; open "
                + RULE_ENTRY + ", write the response block as an object (e.g."
                + " {\\\"status\\\":200,\\\"body\\\":{\\\"code\\\":0}}) and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.response_not_object", offendingValue);
    }

    public static ServiceException jsonMalformed(String fieldLabel, String offendingValue, String parserReason) {
        String message = "The content of " + fieldLabel + " - \"" + trimForDisplay(offendingValue)
                + "\" - is not valid JSON: " + parserReason + "; open " + RULE_ENTRY
                + ", fix that block (you can validate the JSON syntax in the editor first)"
                + " and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.rule.json_malformed", fieldLabel, trimForDisplay(offendingValue), parserReason);
    }

    public static ServiceException blankRequired(String fieldKey, String entryKey) {
        String message = plain(fieldKey) + " cannot be empty - the save gate cannot persist the row"
                + " without it; open " + plain(entryKey) + ", fill in " + plain(fieldKey)
                + " and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.field.blank_required", label(fieldKey), label(entryKey));
    }

    public static ServiceException tooLong(String fieldKey, int maxLen, int actualLen) {
        String message = plain(fieldKey) + " carries " + actualLen + " characters, above the limit of "
                + maxLen + ", so list columns and search would distort; open the matching"
                + " form, shorten " + plain(fieldKey) + " to at most " + maxLen
                + " characters and submit again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.field.too_long", label(fieldKey), maxLen, actualLen);
    }

    public static ServiceException valueNotAllowed(String fieldKey, String value,
            List<String> allowed, String entryKey) {
        String message = plain(fieldKey) + " does not support \"" + (value == null ? "(empty)" : value)
                + "\"; allowed values: " + String.join(" / ", allowed) + "; open " + plain(entryKey)
                + ", change " + plain(fieldKey) + " to one of the allowed values and submit"
                + " again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.field.value_not_allowed", label(fieldKey), value,
                        String.join(" / ", allowed), label(entryKey));
    }

    /**
     * Param wrapper for display copy: the api-layer renderer resolves the key
     * in the reader's language before interpolation.
     */
    private static Map<String, String> label(String key) {
        return Map.of("key", key);
    }

    /**
     * English fallback copy of the labels above, so the legacy sentence keeps
     * quoting the on-screen field and repair entry when a client cannot render
     * the locale keys.
     */
    private static final Map<String, String> LABEL_FALLBACKS = Map.ofEntries(
            Map.entry(SPACE_NAME_FIELD, "\"Space name\""),
            Map.entry(RULE_NAME_FIELD, "\"Rule name\""),
            Map.entry(SCENARIO_NAME_FIELD, "\"Name\""),
            Map.entry(PATH_FIELD, "\"Path\""),
            Map.entry(BASE_PATH_MODE_FIELD, "\"Base path mode\""),
            Map.entry(AUTH_MODE_FIELD, "\"Auth mode\""),
            Map.entry(MISS_POLICY_FIELD, "\"Miss policy (miss ladder)\""),
            Map.entry(METHOD_FIELD, "\"Method\""),
            Map.entry(PATH_MATCH_TYPE_FIELD, "\"Path match type\""),
            Map.entry(ORIGIN_FIELD, "\"Origin\""),
            Map.entry(SPACE_ENTRY_KEY, SPACE_ENTRY),
            Map.entry(RULE_ENTRY_KEY, RULE_ENTRY),
            Map.entry(SCENARIO_ENTRY_KEY, SCENARIO_ENTRY));

    /** English fallback words for the legacy sentence; never a raw dotted key. */
    private static String plain(String key) {
        String labeled = LABEL_FALLBACKS.get(key);
        if (labeled != null) {
            return labeled;
        }
        return key.substring(key.lastIndexOf('.') + 1).replace('_', ' ');
    }

    public static ServiceException bindingSpaceMissing(long spaceId) {
        String message = "The attached mock space (ID=" + spaceId + ") does not exist - it may have"
                + " been deleted; open " + BINDING_ENTRY + ", confirm the space is still on"
                + " the list, then re-pick it from the \"Mock space\" dropdown on the case"
                + " / regression-suite form and save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.binding.space_missing", spaceId);
    }

    public static ServiceException bindingSpaceOtherProject(long spaceId) {
        String message = "The mock space ID=" + spaceId + " belongs to another project, so the"
                + " cross-project binding is refused (a space only serves traffic of its"
                + " owning project); pick one of this project's own spaces in the \"Mock"
                + " space\" dropdown, or create and publish a new space for this project"
                + " on " + BINDING_ENTRY + ", then save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.binding.space_other_project", spaceId);
    }

    public static ServiceException bindingSpaceDraft(long spaceId) {
        String message = "The mock space ID=" + spaceId + " is still in \"Draft\" status - before"
                + " publication it serves nothing and has no runnable rules; open "
                + BINDING_ENTRY + ", find the row and click \"Publish space\", then save"
                + " the case / regression suite again (or bind another published space"
                + " first)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.binding.space_draft", spaceId);
    }

    public static ServiceException bindingSpaceRetired(long spaceId) {
        String message = "The mock space ID=" + spaceId + " is \"Retired\", a final state - it no"
                + " longer serves and new bindings may not point at a retired space; pick"
                + " another published space in the \"Mock space\" dropdown, or copy that"
                + " space into a new one on " + BINDING_ENTRY + ", then save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.binding.space_retired", spaceId);
    }

    public static ServiceException stubVersionStale(long stubId, int expectedVersion, Integer code) {
        String message = "Rule ID=" + stubId + " was changed by someone else, so the version "
                + expectedVersion + " you submitted is stale - the save was not applied to"
                + " avoid overwriting their edits; open the Mock Docs page, click \"Edit\""
                + " on that row to reload the latest content, then re-apply your change and"
                + " submit again";
        return new ServiceException(message, code)
                .withMessageKey("mock.stub.version_stale", stubId, expectedVersion);
    }

    public static ServiceException stubMissing(long stubId) {
        String message = "No mock rule with ID=" + stubId + " exists - it may have been deleted;"
                + " open the Mock Docs page and confirm the row by name in the rule list;"
                + " if it is gone, create a new one via \"New rule (structured)\" first";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.stub.not_found", stubId);
    }

    public static ServiceException stateColumnsWithoutScenario() {
        String message = "The rule's scenario state columns (enter state / advance state) carry"
                + " values while the scenario name is empty - without a state machine"
                + " these two columns can never fire; open the \"New rule (structured)\""
                + " / \"Edit mock rule\" form, fill in the scenario name bound to a"
                + " machine of this space, or clear both state columns and save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.stub.state_without_scenario");
    }

    public static ServiceException stubSpaceMissing(long spaceId) {
        String message = "No mock space with ID=" + spaceId + " exists, so the rule has no space to"
                + " belong to; open " + BINDING_ENTRY + ", create (or restore) the space"
                + " with \"New Mock Space\", then configure the rule on the Mock Docs page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.stub.space_missing", spaceId);
    }

    public static ServiceException scenarioGhost(String scenarioName) {
        String message = "The scenario \"" + scenarioName + "\" does not exist in this space - the"
                + " rule is bound to a state machine that is not there and can never fire;"
                + " open " + SCENARIO_ENTRY + " and create it first, or open " + RULE_ENTRY
                + ", clear the scenario name and save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.scenario.ghost", scenarioName);
    }

    /** Duplicate-routing block raised while saving a mock rule. */
    public static ServiceException stubDedupBlocked(long matchedId, String ruleName, Integer code) {
        String message = "This space already holds an identical routing rule (ID=" + matchedId
                + ", name \"" + ruleName + "\"), so the duplicate save was blocked; open the"
                + " Mock Docs page, click \"Edit\" on that row and adjust the existing entry"
                + " - or change method / path / matcher block if this really is a different"
                + " rule. The check itself can be switched off: set ai.dedup.enabled to 0 on"
                + " the System Configs page (the change applies immediately)";
        return new ServiceException(message, code)
                .withMessageKey("mock.stub.dedup_blocked", matchedId, ruleName);
    }

    /** Duplicate scenario name inside one space. */
    public static ServiceException scenarioNameDuplicate(String name, Integer code) {
        String message = "A scenario named \"" + name + "\" already exists in this space - scenario"
                + " names are unique per space; open " + SCENARIO_ENTRY + ", change \"Name\""
                + " to another value (the current list shows on the Scenarios page) and save"
                + " again";
        return new ServiceException(message, code)
                .withMessageKey("mock.scenario.name_duplicate", name);
    }

    /** Scenario row that no longer exists. */
    public static ServiceException scenarioMissing(long scenarioId) {
        String message = "No scenario with ID=" + scenarioId + " exists in this project - it may have"
                + " been deleted; open " + BINDING_ENTRY + ", enter the space's \"Space"
                + " Workbench\" and re-pick the scenario on the Scenarios page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.scenario.not_found", scenarioId);
    }

    /** Scenario work against a space that is not there anymore. */
    public static ServiceException scenarioSpaceMissing(long spaceId) {
        String message = "Mock space ID=" + spaceId + " does not exist, so scenarios have no space to"
                + " live in; open " + BINDING_ENTRY + ", click \"New Mock Space\" to create"
                + " (or restore) the space first, then configure scenarios on the Scenarios"
                + " page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mock.scenario.space_missing", spaceId);
    }

    /** Keeps the echoed payload readable when a whole document was submitted. */
    private static String trimForDisplay(String value) {
        String text = value == null ? "" : value.trim();
        return text.length() <= 80 ? text : text.substring(0, 80) + "…";
    }
}
