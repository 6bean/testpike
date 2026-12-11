package com.sixbean.testpike.api.mcp.domain.component;

import java.util.List;

/**
 * Locale tracks for MCP in-session confirmation receipt copy
 * (locale follow-through): an external-agent reply carries user-facing sentences, so the
 * next-step guidance follows the request UI locale resolved from X-Locale
 * (same single rule as the HTTP door — R40). Identifiers such as the tool
 * name stay unchanged on both tracks; an unresolvable tag falls back to the
 * Chinese default exactly like the resolver does.
 */
public final class McpReceiptCopy {

    /** English track of the confirm next-step sentence. */
    public static final String NEXT_STEP_EN = "Call mcp.review.confirm in this conversation "
            + "(decision=accept to persist, reject to discard); no platform sign-in is required.";

    /** Chinese track: the pre-existing receipt sentence kept byte-identical. */
    public static final String NEXT_STEP_ZH = // no-cjk-keep: user-facing MCP receipt zh track, pending locale-resource migration (YH cleanup batch family)
            "在会话内调用 mcp.review.confirm（decision=accept 落库 / reject 作废），无需登录平台界面";

    /** Keys mirrored from the core settlement outcome (must stay identical). */
    public static final String KEY_EXECUTED = "errors.mcp.confirm.executed";
    public static final String KEY_REJECTED = "errors.mcp.confirm.rejected";

    /** English track: the draft executed as written, summary appended. */
    public static final String OUTCOME_EXECUTED_EN = "Executed as drafted: ";

    /** English track: the draft was rejected, nothing changed. */
    public static final String OUTCOME_REJECTED_EN = "Draft rejected, nothing changed: ";

    /** Chinese track of the executed headline. */
    public static final String OUTCOME_EXECUTED_ZH =
            "已按草案执行："; // no-cjk-keep: user-facing MCP receipt zh track

    /** Chinese track of the rejected headline. */
    public static final String OUTCOME_REJECTED_ZH =
            "已拒绝该草案，未做任何变更："; // no-cjk-keep: user-facing MCP receipt zh track

    private McpReceiptCopy() {
    }

    /**
     * Render the settlement headline for one locale tag. The core outcome key
     * selects the sentence and the first parameter carries the draft summary;
     * an unknown or unkeyed outcome keeps the backend sentence untouched.
     */
    public static String confirmOutcome(String messageKey, List<?> params, String fallback,
                                        String localeTag) {
        boolean english = "en-US".equals(com.sixbean.testpike.common.config.XLocaleResolver
                .normalizeTag(localeTag));
        String summary = params == null || params.isEmpty() || params.get(0) == null
                ? "" : String.valueOf(params.get(0));
        if (KEY_EXECUTED.equals(messageKey)) {
            return (english ? OUTCOME_EXECUTED_EN : OUTCOME_EXECUTED_ZH) + summary;
        }
        if (KEY_REJECTED.equals(messageKey)) {
            return (english ? OUTCOME_REJECTED_EN : OUTCOME_REJECTED_ZH) + summary;
        }
        return fallback;
    }

    /**
     * Pick the receipt sentence for one locale tag through the shared
     * normalisation rule: only an en track selects English; anything else
     * (missing, blank, unsupported) keeps the Chinese default.
     */
    public static String sessionConfirmNextStep(String localeTag) {
        return "en-US".equals(com.sixbean.testpike.common.config.XLocaleResolver
                .normalizeTag(localeTag)) ? NEXT_STEP_EN : NEXT_STEP_ZH;
    }

    /**
     * Render the per-token allowlist refusal (reported gap 3) for one locale
     * track. Both tracks name the exact tool literal and the same fix path so
     * the caller can act without guessing; only the en tag selects English,
     * mirroring the single resolver rule above.
     */
    public static String allowlistRefusal(String toolName, String localeTag) {
        boolean english = "en-US".equals(com.sixbean.testpike.common.config.XLocaleResolver
                .normalizeTag(localeTag));
        if (english) {
            return "Tool '" + toolName + "' is not enabled for this API token: edit the token on the"
                    + " API Token page, tick this tool in the tool allowlist and save, then retry.";
        }
        return "工具 '" + toolName + "' 未在此 API 令牌的工具白名单内：请在 API 令牌页面编辑该令牌，在工具白名单中勾选该工具并保存，然后重试。"; // no-cjk-keep: user-facing MCP refusal zh track, pending locale-resource migration (YH cleanup batch family)
    }
}
