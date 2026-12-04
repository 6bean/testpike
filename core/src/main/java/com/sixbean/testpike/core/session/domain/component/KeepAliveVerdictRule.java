package com.sixbean.testpike.core.session.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * User-owned keep-alive verdict rule: which answer of one keep-alive round means
 * "this login is no longer valid".
 * <p>Nothing about the target platform is hardcoded here — the shipped preset is
 * only a starting point the operator can replace per row (or globally through the
 * {@code session.keepalive.default-expiry-rule} key). That keeps the judgement a
 * configuration value instead of a hidden branch: real platforms answer 200 with a
 * changes per project.
 * <p>Rule document shape (stored as JSON on the row):
 * <pre>{@code
 * { "onMatch": "expired", // or "alive": only this answer counts as alive
 * "rows": [ {"type":"status","op":"in","expect":[401,403]},
 * {"type":"bodyCode","op":"in","path":"code","expect":[401,403]},
 * }</pre>
 * Rows are OR-ed. Supported types: {@code status}, {@code location},
 * {@code bodyCode} (JSON field, {@code path} defaults to {@code code}; dotted paths
 * allowed, e.g. {@code data.code}), {@code bodyText}. Supported ops: {@code eq},
 * {@code ne}, {@code in}, {@code notIn}, {@code gt}, {@code gte}, {@code lt},
 * {@code lte}, {@code contains}, {@code notContains}, {@code regex}.
 * <p>Fail-safe: an unparsable document is refused at save time (the author sees the
 * offending row), and at run time it degrades to the shipped preset rather than
 * silently declaring every answer healthy.
 */
public final class KeepAliveVerdictRule {

    public static final String ON_MATCH_EXPIRED = "expired";
    public static final String ON_MATCH_ALIVE = "alive";

    /** Field the operator can point {@code bodyCode} rows at. */
    private static final String DEFAULT_CODE_PATH = "code";

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Shipped starting point. Two evidence families are preset because they are
     * unambiguous:
     * <ul>
     * <li>transport-level refusal — 401/403 on the wire;</li>
     * <li>the target's own expiry wording in the body (token expired / login
     * expired / session expired, in Chinese or English). A 200 envelope that says
     * the token is expired is the platform telling us the session is dead; ignoring
     * it was the false-green path (a keep-alive round reported healthy while the
     * body said the token had expired).</li>
     * </ul>
     * A bare {@code code=401/403} inside a 200 envelope is deliberately NOT preset:
     * permission-controlled endpoints use the same code to mean "this account lacks
     * a grant for this resource", which says nothing about whether the login is
     * alive — presetting it declared such rows dead on the first keep-alive round.
     * Operators keep that power by adding the bodyCode row themselves; the row that
     * matters here (an explicit expiry sentence) is evidence the operator wants
     * out of the box.
     */
    public static final String PRESET_EXPIRED =
            "{\"onMatch\":\"expired\",\"rows\":["
                    + "{\"type\":\"status\",\"op\":\"in\",\"expect\":[401,403]},"
                    + "{\"type\":\"bodyText\",\"op\":\"regex\",\"expect\":"
                    + "\"令牌已过期|令牌过期|登录已过期|登录状态已失效|会话已过期|会话失效|请先登录|请重新登录|token expired|token is expired|session expired|session has expired|not logged in|login required\"}]}"; // no-cjk-keep: shipped rule value matches the target platform's own expiry wording

    private KeepAliveVerdictRule() {
    }

    /** One rule row as authored on screen. */
    public record Row(String type, String op, String path, List<String> expect, String expectText) {
    }

    /** Parsed document: what to look for, and what a hit means. */
    public record Rule(String onMatch, List<Row> rows, String source) {

        public boolean aliveOnlyOnMatch() {
            return ON_MATCH_ALIVE.equalsIgnoreCase(onMatch);
        }
    }

    /**
     * Does a 200 envelope itself report an authorization denial?
     * <p>Used by the "is this address public?" detector only: an answer that refuses on
     * permission proves the resource checks the caller, so it can never be read as a
     * public page. It is deliberately NOT part of the shipped keep-alive preset — there
     * the same shape means "this account lacks a grant", which says nothing about
     * whether the login is still alive.
     */
    public static boolean envelopeDenial(String bodyText) {
        if (bodyText == null || bodyText.isBlank()) {
            return false;
        }
        Rule probe = parse("{\"onMatch\":\"expired\",\"rows\":["
                + "{\"type\":\"bodyCode\",\"op\":\"in\",\"path\":\"code\",\"expect\":[401,403]},"
                + "{\"type\":\"bodyCode\",\"op\":\"in\",\"path\":\"data.code\",\"expect\":[401,403]}]}");
        return expired(probe, 200, null, bodyText);
    }

    /** True when the answer has to be treated as "login no longer valid". */
    public static boolean expired(Rule rule, int status, String location, String bodyText) {
        if (rule == null || rule.rows().isEmpty()) {
            // No rule configured: the shipped preset keeps the historical behaviour.
            rule = parse(PRESET_EXPIRED);
        }
        boolean matched = false;
        for (Row row : rule.rows()) {
            if (rowMatched(row, status, location, bodyText)) {
                matched = true;
                break;
            }
        }
        return rule.aliveOnlyOnMatch() ? !matched : matched;
    }

    /**
     * The one judgement every face of this rule shares — keep-alive round, enable
     * pre-check and the manual trial all call this, so the three doors cannot drift
     * apart again (before this, the trial judged on the wire only and answered VALID
     * for an envelope that said the token had expired).
     *
     * <p>Order: transport structure (5xx / odd redirect = UNKNOWN), then the
     * operator's rule, then the login-shell guard for a 2xx that is really a
     * sign-in page.
     */
    public static Verdict
            verdict(Rule rule, int status, String location, String bodyText) {
        Verdict structural =
                ProbeExchangeRunner.verdictOf(status, location);
        if (expired(rule, status, location, bodyText)
                || structural == Verdict.EXPIRED) {
            return Verdict.EXPIRED;
        }
        if (structural == Verdict.UNKNOWN) {
            return Verdict.UNKNOWN;
        }
        return ProbeExchangeRunner.looksLikeLoginShell(bodyText)
                ? Verdict.EXPIRED
                : Verdict.VALID;
    }

    /**
     * True when a stored document is one of the shipped presets and therefore never
     * carried an operator decision. Such a row follows the CURRENT preset instead of
     * freezing an outdated judgement: the previous wire-only preset was persisted by
     * the enable door, and after it was superseded those rows kept answering healthy
     * for an envelope that explicitly said the token had expired. Any hand-authored
     * deviation is left exactly as written.
     */
    public static boolean looksLikeShippedPreset(Rule rule) {
        if (rule == null) {
            return false;
        }
        Rule current = parse(PRESET_EXPIRED);
        if (sameDocument(rule, current)) {
            return true;
        }
        // The earlier shipped shape: one expired-means-dead status row for 401/403.
        if (rule.rows().size() != 1 || !ON_MATCH_EXPIRED.equalsIgnoreCase(rule.onMatch())) {
            return false;
        }
        Row row = rule.rows().get(0);
        return "status".equals(row.type()) && "in".equals(row.op())
                && row.expect() != null && row.expect().size() == 2
                && row.expect().stream().anyMatch(v -> sameNumber(401, v))
                && row.expect().stream().anyMatch(v -> sameNumber(403, v));
    }

    private static boolean sameDocument(Rule left, Rule right) {
        if (left == null || right == null || left.rows().size() != right.rows().size()
                || !left.onMatch().equalsIgnoreCase(right.onMatch())) {
            return false;
        }
        for (int i = 0; i < left.rows().size(); i++) {
            Row a = left.rows().get(i);
            Row b = right.rows().get(i);
            if (!java.util.Objects.equals(a.type(), b.type())
                    || !java.util.Objects.equals(a.op(), b.op())
                    || !java.util.Objects.equals(nullToEmpty(a.path()), nullToEmpty(b.path()))
                    || !java.util.Objects.equals(a.expect(), b.expect())
                    || !java.util.Objects.equals(nullToEmpty(a.expectText()), nullToEmpty(b.expectText()))) {
                return false;
            }
        }
        return true;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** Names the first row that matched, so the screen can say why (empty when none). */
    public static String matchedRowLabel(Rule rule, int status, String location, String bodyText) {
        if (rule == null) {
            return "";
        }
        for (Row row : rule.rows()) {
            if (rowMatched(row, status, location, bodyText)) {
                return humanLabel(row);
            }
        }
        return "";
    }

    
    public static String humanLabel(Row row) {
        String subject = switch (row.type() == null ? "" : row.type()) {
            case "status" -> "HTTP 状态";
            case "location" -> "跳转地址";
            case "bodyCode" -> "响应体 " + (row.path() == null || row.path().isBlank()
                    ? DEFAULT_CODE_PATH : row.path());
            case "bodyText" -> "响应正文";
            default -> row.type();
        };
        String verb = switch (row.op() == null ? "" : row.op()) {
            case "eq" -> "等于";
            case "ne" -> "不等于";
            case "in" -> "属于";
            case "notIn" -> "不属于";
            case "gt" -> "大于";
            case "gte" -> "大于等于";
            case "lt" -> "小于";
            case "lte" -> "小于等于";
            case "contains" -> "包含";
            case "notContains" -> "不包含";
            case "regex" -> "匹配正则";
            default -> row.op();
        };
        String expectation = row.expect() == null || row.expect().isEmpty()
                ? row.expectText() : String.join("、", row.expect());
        return subject + " " + verb + " " + expectation;
    }

    /**
     * Parses a stored/authored document.
     *
     * @throws IllegalArgumentException with an operator-facing sentence when the
     *         document or one row cannot be used (called before persisting).
     */
    public static Rule parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = JSON.readTree(raw);
        } catch (Exception malformed) {
            throw new ServiceException("Keep-alive verdict rule is not valid JSON: " + malformed.getMessage()
                    + " - open the Login State Ledger page, click Keep-alive on this row, change the Verdict"
                    + " rule, and save again.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveRuleNotJson", String.valueOf(malformed.getMessage()));
        }
        String onMatch = root.path("onMatch").asText(ON_MATCH_EXPIRED);
        if (!ON_MATCH_EXPIRED.equalsIgnoreCase(onMatch) && !ON_MATCH_ALIVE.equalsIgnoreCase(onMatch)) {
            throw new ServiceException("Keep-alive verdict rule onMatch must be expired (match means expired) or "
                    + "alive (only a match counts as alive); got " + onMatch
                    + " - open the Login State Ledger page, click Keep-alive on this row, pick one of the two"
                    + " meanings in the Verdict rule, and save again.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveRuleOnMatchInvalid", onMatch);
        }
        JsonNode rowsNode = root.path("rows");
        if (!rowsNode.isArray() || rowsNode.isEmpty()) {
            throw new ServiceException("Keep-alive verdict rule needs at least one condition row:"
                    + " add a row of type / operator / expected value - open the Login State Ledger page,"
                    + " click Keep-alive on this row, and add a condition in the Verdict rule."
                    + " Example: type=status, op=in, expect=401", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveRuleRowsEmpty");
        }
        List<Row> rows = new ArrayList<>();
        int index = 0;
        for (JsonNode node : rowsNode) {
            index++;
            String type = node.path("type").asText("");
            String op = node.path("op").asText("");
            if (!SUPPORTED_TYPES.contains(type)) {
                throw new ServiceException("Row " + index + " condition type \"" + type
                        + "\" is not supported; allowed: status (HTTP status), location (redirect target), "
                        + "bodyCode (response body field), bodyText (response body text) - open the Login State"
                        + " Ledger page, click Keep-alive on this row, and pick one of those types in the"
                        + " Verdict rule.", BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("sessionState.keepaliveRuleTypeUnsupported", index, type);
            }
            if (!SUPPORTED_OPS.contains(op)) {
                throw new ServiceException("Row " + index + " operator \"" + op
                        + "\" is not supported; allowed: eq, ne, in, notIn, gt, gte, lt, lte, contains,"
                        + " notContains, regex - open the Login State Ledger page, click Keep-alive on this"
                        + " row, and pick one of those operators in the Verdict rule.",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("sessionState.keepaliveRuleOpUnsupported", index, op);
            }
            List<String> expect = new ArrayList<>();
            JsonNode expectNode = node.path("expect");
            if (expectNode.isArray()) {
                for (JsonNode one : expectNode) {
                    expect.add(one.asText("").strip());
                }
            } else if (!expectNode.isMissingNode() && !expectNode.isNull()) {
                expect.add(expectNode.asText("").strip());
            }
            String expectText = node.path("expectText").asText("");
            if (expect.isEmpty() && expectText.isBlank()) {
                throw new ServiceException("Row " + index + " has no expected value: fill in the value"
                        + " to compare against - open the Login State Ledger page, click Keep-alive on this"
                        + " row, and enter the expected value in the Verdict rule."
                        + " Example: expect=401", BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("sessionState.keepaliveRuleExpectMissing", index);
            }
            if ("regex".equals(op)) {
                try {
                    Pattern.compile(expect.isEmpty() ? expectText : expect.get(0));
                } catch (PatternSyntaxException badRegex) {
                    throw new ServiceException("Row " + index + " regular expression is invalid: "
                            + badRegex.getDescription() + " - open the Login State Ledger page, click"
                            + " Keep-alive on this row, and enter a valid regular expression in the"
                            + " Verdict rule.", BizErrorCode.VALIDATION_ERROR)
                            .withMessageKey("sessionState.keepaliveRuleRegexInvalid", index,
                                    String.valueOf(badRegex.getDescription()));
                }
            }
            rows.add(new Row(type, op, node.path("path").asText(""), List.copyOf(expect), expectText));
        }
        return new Rule(onMatch.toLowerCase(Locale.ROOT), List.copyOf(rows), raw);
    }

    private static final List<String> SUPPORTED_TYPES = List.of("status", "location", "bodyCode", "bodyText");
    private static final List<String> SUPPORTED_OPS = List.of("eq", "ne", "in", "notIn", "gt", "gte", "lt",
            "lte", "contains", "notContains", "regex");

    private static boolean rowMatched(Row row, int status, String location, String bodyText) {
        String op = row.op() == null ? "" : row.op();
        String expectations = row.expect() == null ? "" : String.join(",", row.expect());
        String single = row.expect() != null && !row.expect().isEmpty()
                ? row.expect().get(0) : row.expectText();
        return switch (row.type()) {
            case "status" -> compareNumbers(String.valueOf(status), op, row.expect());
            case "location" -> compareText(location == null ? "" : location, op, single);
            case "bodyCode" -> compareText(codeValue(bodyText, row.path()), op, single, expectations);
            case "bodyText" -> compareText(bodyText == null ? "" : bodyText, op, single);
            default -> false;
        };
    }

    /** Dotted-path read of a JSON field (blank/missing answers an empty string). */
    public static String codeValue(String bodyText, String path) {
        if (bodyText == null || bodyText.isBlank()) {
            return "";
        }
        String text = bodyText.strip();
        if (!text.startsWith("{")) {
            return "";
        }
        try {
            JsonNode node = JSON.readTree(text);
            String effective = path == null || path.isBlank() ? DEFAULT_CODE_PATH : path.strip();
            String direct = readPath(node, effective);
            if (!direct.isEmpty() || effective.startsWith("data.")) {
                return direct;
            }
            // Many platforms wrap the payload: when the top-level field is absent, the
            // same field under data answers (matches how the envelope is authored).
            return readPath(node, "data." + effective);
        } catch (Exception unparsable) {
            return "";
        }
    }

    private static String readPath(JsonNode node, String dottedPath) {
        for (String segment : dottedPath.split("\\.")) {
            node = node.path(segment);
            if (node.isMissingNode() || node.isNull()) {
                return "";
            }
        }
        return node.isNumber() ? String.valueOf(node.asInt()) : node.asText("");
    }

    private static boolean compareNumbers(String actual, String op, List<String> expect) {
        try {
            double a = Double.parseDouble(actual);
            if ("in".equals(op) || "notIn".equals(op)) {
                boolean hit = expect != null && expect.stream().anyMatch(e -> e != null
                        && !e.isBlank() && sameNumber(a, e));
                return "in".equals(op) == hit;
            }
            if (expect == null || expect.isEmpty()) {
                return false;
            }
            double e = Double.parseDouble(expect.get(0).strip());
            return switch (op) {
                case "eq" -> a == e;
                case "ne" -> a != e;
                case "gt" -> a > e;
                case "gte" -> a >= e;
                case "lt" -> a < e;
                case "lte" -> a <= e;
                default -> false;
            };
        } catch (NumberFormatException notANumber) {
            return false;
        }
    }

    private static boolean sameNumber(double actual, String expected) {
        try {
            return Double.parseDouble(expected.strip()) == actual;
        } catch (NumberFormatException notANumber) {
            return false;
        }
    }

    private static boolean compareText(String actual, String op, String single) {
        return compareText(actual, op, single, "");
    }

    private static boolean compareText(String actual, String op, String single, String commaJoined) {
        String value = actual == null ? "" : actual;
        return switch (op == null ? "" : op) {
            case "eq" -> value.equals(single);
            case "ne" -> !value.equals(single);
            case "contains" -> !single.isEmpty() && value.contains(single);
            case "notContains" -> single.isEmpty() || !value.contains(single);
            case "regex" -> {
                try {
                    yield Pattern.compile(single).matcher(value).find();
                } catch (PatternSyntaxException | NullPointerException badRegex) {
                    yield false;
                }
            }
            case "in" -> containsAny(value, commaJoined);
            case "notIn" -> !containsAny(value, commaJoined);
            default -> false;
        };
    }

    private static boolean containsAny(String value, String commaJoined) {
        if (commaJoined == null || commaJoined.isBlank()) {
            return false;
        }
        for (String part : commaJoined.split(",")) {
            if (!part.isBlank() && value.equals(part.strip())) {
                return true;
            }
        }
        return false;
    }
}
