package com.sixbean.testpike.common.genkit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.util.JsonOutputExtractor;
import com.sixbean.testpike.common.util.ExpectMatchContract;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic assembly for the non-UI action family's mechanical gaps
 * <p>Runs outside the deliberation ring, before any budgeted re-issue: the
 * model has no stable concept of this field vocabulary (endpoint does not
 * enforce constrained decoding), while the fixes themselves are anchored
 * facts — a unique project connection name, a url already in the step, an
 * action that takes no locator, a placeholder's legal lexicon. Anything the
 * machine cannot close without guessing is annotated, never invented.
 * <p>Rule sources stay single: this class only mutates the draft; whether a
 * script is contract-valid is decided solely by
 * {@code ActionJsonValidator}/{@code NonUiActionContract} downstream — no
 * second validation semantics here (R40).
 */
public class ScriptMechanicalGapFiller {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Legal ENV/DATA/CRED lexicon: underscore identifier, dots forbidden. */
    private static final Pattern LEXICON_FIXED =
            Pattern.compile("(?:ENV|DATA|CRED):[A-Za-z_][A-Za-z0-9_]*");
    /** Dotted keys of the fixed-lexicon families: repairable by underscore form. */
    private static final Pattern DOTTED_FIXED_KEY =
            Pattern.compile("(ENV|DATA|CRED):([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)");
    /** Actions whose conn field the project connection list can close. */
    private static final List<String> SQL_ACTIONS = List.of("sql.assert", "sql.query");
    /** Narrative fields that are display text, never execution payloads. */
    private static final String FIELD_DESCRIPTION = "description";
    /** Any {{PREFIX:key}} token; the key shape decides usability. */
    private static final Pattern ANY_TEMPLATE_TOKEN =
            Pattern.compile("\\{\\{\\s*([A-Za-z_]+)\\s*:([^}]*)\\}\\}");

    /**
     * @param actionJson     stage-2 script draft (may be prose-wrapped; extraction
     *                       follows the same JsonOutputExtractor seam as the validator)
     * @param connCandidates enabled database connection names resolved for the
     *                       draft's project × environment (names only — values
     *                       and credentials never reach this component)
     */
    public ScriptGapFillResult fill(String actionJson, List<String> connCandidates) {
        JsonNode root;
        try {
            root = MAPPER.readTree(JsonOutputExtractor.extractJson(actionJson));
        } catch (Exception unparsable) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
        if (root == null || !root.isObject()) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
        List<String> notes = new ArrayList<>();
        ObjectNode object = (ObjectNode) root;
        fillStepArray(object, "steps", connCandidates, notes);
        fillStepArray(object, "setup", connCandidates, notes);
        try {
            return new ScriptGapFillResult(MAPPER.writeValueAsString(object), notes);
        } catch (Exception serialization) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
    }

    private void fillStepArray(ObjectNode root, String field, List<String> connCandidates,
                               List<String> notes) {
        JsonNode array = root.path(field);
        if (!array.isArray()) {
            return;
        }
        ArrayNode steps = (ArrayNode) array;
        List<JsonNode> kept = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            int stepNo = i + 1;
            JsonNode stepNode = steps.get(i);
            if (!(stepNode instanceof ObjectNode step)) {
                kept.add(stepNode);
                continue;
            }
            String action = step.path("action").asText("");
            normalizePlaceholders(step);
            if ("expect".equals(action)) {
                normalizeExpectMatchType(step, "第 " + stepNo + " 步 ", notes);
            }
            if ("if".equals(action) || "loop".equals(action)) {
                normalizeNestedSteps(step, notes);
            }
            switch (action) {
                case "console.assert" -> {
                    if (step.has("target")) {
                        step.remove("target");
                        notes.add("第 " + stepNo + " 步 console.assert 不需要定位符，"
                                + "已删除多余的 target（其余字段未动）");
                    }
                    kept.add(step);
                }
                case "net.assert" -> kept.addAll(handleNetAssert(step, stepNo, notes));
                default -> {
                    if (SQL_ACTIONS.contains(action)) {
                        kept.addAll(handleSqlStep(step, stepNo, connCandidates, notes));
                    } else {
                        kept.add(step);
                    }
                }
            }
        }
        steps.removeAll();
        kept.forEach(steps::add);
    }

    /** conn gap closed only by an unambiguous anchor; never by a guess. */
    private List<JsonNode> handleSqlStep(ObjectNode step, int stepNo,
                                         List<String> connCandidates, List<String> notes) {
        String action = step.path("action").asText();
        JsonNode conn = step.get("conn");
        boolean missing = conn == null || conn.isNull() || conn.asText("").isBlank();
        if (!missing) {
            return List.of(step);
        }
        if (connCandidates.size() == 1) {
            step.put("conn", connCandidates.get(0));
            return List.of(step);
        }
        if (connCandidates.isEmpty()) {
            notes.add("第 " + stepNo + " 步 " + action + " 缺 conn，且项目×环境没有启用中的数据库"
                    + "连接，本步数据库校验已跳过（处理办法：先在环境管理中配置数据库连接"
                    + "后重新生成，或人工补写页面断言步骤）");
            return List.of();
        }
        notes.add("第 " + stepNo + " 步 " + action + " 缺 conn，项目×环境存在 "
                + connCandidates.size() + " 个启用连接（候选："
                + String.join("、", connCandidates) + "），无法机械判定，需人工精化："
                + "请在该步 conn 中指定连接名后重新校验");
        return List.of(step);
    }

    /** match derived from a url already in the step, else the step is dropped. */
    private List<JsonNode> handleNetAssert(ObjectNode step, int stepNo, List<String> notes) {
        JsonNode match = step.get("match");
        if (match != null && match.isObject() && !match.isEmpty()) {
            return List.of(step);
        }
        String url = step.path("url").asText("");
        String pattern = deriveUrlPattern(url);
        if (pattern != null) {
            ObjectNode derived = MAPPER.createObjectNode();
            derived.put("urlPattern", pattern);
            step.set("match", derived);
            return List.of(step);
        }
        step.remove("match");
        notes.add("第 " + stepNo + " 步 net.assert 缺 match 且步内无 url 可派生，"
                + "本步网络断言已跳过（处理办法：补写 match.urlPattern 后重新生成）");
        return List.of();
    }

    private String deriveUrlPattern(String url) {
        if (url.isBlank() || !url.startsWith("http")) {
            return null;
        }
        try {
            String path = new java.net.URI(url).getPath();
            if (path == null || path.isBlank() || "/".equals(path)) {
                String host = new java.net.URI(url).getHost();
                return host == null ? null : "*/" + host + "*";
            }
            String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
            return "*/" + trimmed + "*";
        } catch (Exception malformed) {
            return null;
        }
    }

    /**
     * Rewrites the repairable dotted ENV/DATA/CRED placeholders inside
     * executable string fields (e.g. {{DATA:brand.code}} → {{DATA:brand_code}});
     * description text and unrepairable shapes are left for the validator.
     */
    private void normalizePlaceholders(ObjectNode step) {
        List<String> fields = new ArrayList<>();
        step.fieldNames().forEachRemaining(fields::add);
        for (String field : fields) {
            JsonNode value = step.get(field);
            if (value == null || !value.isTextual()) {
                continue;
            }
            if (FIELD_DESCRIPTION.equals(field)) {
                // Narrative text keeps its wording; only an illustration echo
                // ({...:...}) is dropped, since it names nothing at all.
                String stripped = stripIllustrationEchoes(value.asText());
                if (!stripped.equals(value.asText())) {
                    step.put(field, stripped);
                }
                continue;
            }
            String normalized = normalizeText(value.asText());
            if (!normalized.equals(value.asText())) {
                step.put(field, normalized);
            }
        }
    }

    private String normalizeText(String text) {
        Matcher dotted = DOTTED_FIXED_KEY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (dotted.find()) {
            String repaired = dotted.group(1) + ":" + dotted.group(2).replace('.', '_');
            if (LEXICON_FIXED.matcher(repaired).matches()) {
                // The match range excludes the {{ }} wrapper, so emit only the
                // repaired inner token.
                dotted.appendReplacement(out, Matcher.quoteReplacement(repaired));
            } else {
                dotted.appendReplacement(out, Matcher.quoteReplacement(dotted.group()));
            }
        }
        dotted.appendTail(out);
        // Keys that do not even match the repairable lexical shape (e.g.
        // {{DATA:.bad}}) are deliberately left untouched: the validator keeps
        // its own verdict instead of a silent machine rewrite. Illustration
        // echoes (an ellipsis key, or a Han metavariable) carry no key at all
        // and can never pass any verdict, so they are read as plain text here.
        return stripIllustrationEchoes(out.toString());
    }

    private String stripIllustrationEchoes(String text) {
        Matcher token = ANY_TEMPLATE_TOKEN.matcher(text);
        StringBuilder out = new StringBuilder();
        while (token.find()) {
            String replacement = isIllustrationKey(token.group(2)) ? "" : token.group();
            token.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        token.appendTail(out);
        return out.toString();
    }

    /** Ellipsis-only, empty or Han-character keys are metavariables, not names. */
    private boolean isIllustrationKey(String key) {
        String trimmed = key == null ? "" : key.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        if (trimmed.chars().allMatch(c -> c == '.' || c == '\u2026' || c == '\u3002')) {
            return true;
        }
        return trimmed.codePoints().anyMatch(
                cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
    }

    /**
     * Writes the contract-canonical match type for an expect step: synonyms are
     * folded onto the canonical value, and the "must not be present" family is
     * expressed as the contract's expect state=detached. Both rewrites keep the
     * assertion meaning; anything without an equivalent stays for the validator.
     */
    private void normalizeExpectMatchType(ObjectNode step, String label, List<String> notes) {
        JsonNode typeNode = step.get("matchType");
        if (typeNode == null || typeNode.isNull()) {
            return;
        }
        String raw = typeNode.asText("");
        String canonical = ExpectMatchContract.canonicalMatchType(raw);
        if (canonical != null) {
            if (!canonical.equals(raw.trim())) {
                step.put("matchType", canonical);
                notes.add(label + "matchType「" + raw.trim() + "」按契约同义归一为「"
                        + canonical + "」（断言语义不变）");
            }
            return;
        }
        if (ExpectMatchContract.isAbsenceType(raw) && hasAssertionAnchor(step)) {
            step.remove("matchType");
            step.put("state", "detached");
            notes.add(label + "matchType「" + raw.trim() + "」表示「不应出现」，"
                    + "已按契约等价改写为 state=detached（页面断言「元素不存在」）");
        }
    }

    private boolean hasAssertionAnchor(ObjectNode step) {
        JsonNode target = step.get("target");
        if (target != null && target.isObject() && !target.isEmpty()) {
            return true;
        }
        JsonNode text = step.get("text");
        return text != null && text.isTextual() && !text.asText().isBlank();
    }

    /** Same two normalizations inside if/loop containers, which nest steps. */
    private void normalizeNestedSteps(ObjectNode container, List<String> notes) {
        normalizeNestedArray(container.path("steps"), notes);
        normalizeNestedArray(container.path("elseSteps"), notes);
    }

    /**
     * Match-type canonical pass for the save door: folds expect-step synonyms
     * onto the contract vocabulary (and the "must not be present" family onto
     * the equivalent state=detached) while touching NOTHING else — no conn
     * stamping, no step drops, no placeholder rewrites, so every other verdict
     * still comes from the validator unchanged. Values without an equivalent
     * are handed back as-is; the alias table stays the single source (R40) and
     * the enum judgement itself is never relaxed.
     */
    public ScriptGapFillResult canonicalizeMatchTypes(String actionJson) {
        JsonNode root;
        try {
            root = MAPPER.readTree(actionJson == null ? "" : actionJson);
        } catch (Exception unparsable) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
        if (root == null || !root.isObject()) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
        List<String> notes = new ArrayList<>();
        ObjectNode object = (ObjectNode) root;
        canonicalizeStepArray(object.path("steps"), notes, false);
        canonicalizeStepArray(object.path("setup"), notes, false);
        try {
            return new ScriptGapFillResult(MAPPER.writeValueAsString(object), notes);
        } catch (Exception serialization) {
            return new ScriptGapFillResult(actionJson, List.of());
        }
    }

    /** The walk mirrors the core save-door validator: every nested container counts. */
    private void canonicalizeStepArray(JsonNode array, List<String> notes, boolean nested) {
        if (!array.isArray()) {
            return;
        }
        int stepNo = 0;
        for (JsonNode child : array) {
            if (!(child instanceof ObjectNode step)) {
                continue;
            }
            stepNo++;
            if ("expect".equals(step.path("action").asText(""))) {
                normalizeExpectMatchType(step,
                        nested ? "嵌套步 " + stepNo + " " : "第 " + stepNo + " 步 ", notes);  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
            }
            canonicalizeStepArray(step.path("steps"), notes, true);
            canonicalizeStepArray(step.path("elseSteps"), notes, true);
        }
    }

    private void normalizeNestedArray(JsonNode array, List<String> notes) {
        if (!array.isArray()) {
            return;
        }
        int stepNo = 0;
        for (JsonNode child : array) {
            if (!(child instanceof ObjectNode step)) {
                continue;
            }
            stepNo++;
            String label = "嵌套步 " + stepNo + " ";
            normalizePlaceholders(step);
            if ("expect".equals(step.path("action").asText(""))) {
                normalizeExpectMatchType(step, label, notes);
            }
            if ("if".equals(step.path("action").asText(""))
                    || "loop".equals(step.path("action").asText(""))) {
                normalizeNestedSteps(step, notes);
            }
        }
    }
}
