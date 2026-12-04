package com.sixbean.testpike.core.session.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.events.domain.component.ProbeRequestMethods;
import com.sixbean.testpike.core.events.domain.component.ProbeTrailRecorder;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.session.api.dto.LoginStateInfo;
import com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/**
 * Enable door for per-row keep-alive.
 *
 * <p>Flipping a row's keep-alive on (or on again after the address changed)
 * runs a synchronous double GET pre-check against the target so a public,
 * login-exempt address can never be enrolled: the first request carries the
 * row's vault material, the second carries nothing at all. A target that
 * answers both rounds with plain 2xx content does not check the session -
 * polling it would "keep alive" a login the target never verifies, and every
 * verdict of the round would be a false green. The verdict family, header
 * assembly and the verified writeback all ride the existing single sources
 * (design ruling sections 5 and 3): nothing here re-implements them.
 *
 * <p>Refusals never half-write: the switch only flips when the pre-check
 * allows it. The one refusal that DOES write is rejected material - it is
 * EXPIRED evidence of the same family the manual "test now" door already
 * feeds into the single {@code markVerified} path, so the light and the five
 * consumption gates stay honest. An unreachable target never voids the row
 * (self-adjudication D1: unreachable is not rejection evidence).
 *
 * <p>Allowed rounds stamp the row with the pre-check verdict so the first
 * scheduled round waits a full interval instead of firing twice in quick
 * succession, and write one event frame: enable and disable are transitions
 * (ruling D8), plain refusals are not.
 */
@Component
public class LoginStateKeepAliveEnableGate {

    /** Row override window, same bounds the global cadence key enforces. */
    private static final int INTERVAL_FLOOR_MINUTES = 5;
    private static final int INTERVAL_CEILING_MINUTES = 1440;

    /** Shell of the body text inspected for login-shell markers. */

    private final NamedParameterJdbcTemplate jdbc;
    private final SessionGovernanceKeys governanceKeys;
    private final LoginStateService loginStateService;
    private final LoginStateKeepAliveRunner keepAliveRunner;
    private final ProbeExchangeRunner runner;
    private final ProbeTrailRecorder trail;

    public LoginStateKeepAliveEnableGate(NamedParameterJdbcTemplate jdbc,
                                         SessionGovernanceKeys governanceKeys,
                                         LoginStateService loginStateService,
                                         LoginStateKeepAliveRunner keepAliveRunner,
                                         ProbeExchangeRunner runner,
                                         TaskEventWriter events) {
        this.jdbc = jdbc;
        this.governanceKeys = governanceKeys;
        this.loginStateService = loginStateService;
        this.keepAliveRunner = keepAliveRunner;
        this.runner = runner;
        this.trail = new ProbeTrailRecorder(events,
                LoginStateKeepAliveRunner.EVENT_JOB_KIND, runner);
    }

    /**
     * Apply the per-row keep-alive switch. Throws ServiceException with the
     * named remedy when the pre-check refuses the enable; silently lands the
     * row change when it passes or when the caller flips the switch off.
     */
    /** Historical shape: when no request-shape fields travel, the round is a bare GET. */
    public void apply(long id, boolean enabled, String url, Integer intervalMinutes) {
        apply(id, enabled, url, intervalMinutes, null, null, null);
    }

    /** Request-shape only (verb + body template); the verdict rule stays the shipped preset. */
    public void apply(long id, boolean enabled, String url, Integer intervalMinutes,
                      String method, String bodyTemplate) {
        apply(id, enabled, url, intervalMinutes, method, bodyTemplate, null);
    }

    /**
     * Full shape: verb + body template + the verdict rule the operator authored.
     * The rule is parsed here so a malformed document is refused at save time with
     * the offending row named — never discovered mid-round on a live session.
     */
    public void apply(long id, boolean enabled, String url, Integer intervalMinutes,
                      String method, String bodyTemplate, String expiryRule) {
        KeepAliveVerdictRule.Rule verdictRule;
        String effectiveRule;
        try {
            effectiveRule = expiryRule == null || expiryRule.isBlank()
                    ? governanceKeys.keepaliveDefaultExpiryRule() : expiryRule;
            KeepAliveVerdictRule.Rule parsed = KeepAliveVerdictRule.parse(effectiveRule);
            // A row still carrying an earlier shipped preset follows the current one,
            // so a preset upgrade (e.g. adding the target's own expiry wording) also
            // reaches rows the enable door stamped before the upgrade.
            if (KeepAliveVerdictRule.looksLikeShippedPreset(parsed)) {
                effectiveRule = governanceKeys.keepaliveDefaultExpiryRule();
                parsed = KeepAliveVerdictRule.parse(effectiveRule);
            }
            verdictRule = parsed;
        } catch (ServiceException unusableRule) {
            // The cause rides as a nested keyed parameter so the reader's language
            // renders both the wrapper and the offending row; the English sentence
            // stays as the fallback when a client cannot resolve keys.
            java.util.Map<String, Object> reason = new java.util.LinkedHashMap<>();
            reason.put("key", "errors." + unusableRule.getMessageKey());
            reason.put("params", unusableRule.getParams() == null
                    ? java.util.List.of() : java.util.List.of(unusableRule.getParams()));
            throw new ServiceException("Keep-alive verdict rule cannot be saved: " + unusableRule.getMessage()
                    + " On the Login State Ledger, click Keep-alive on this row, fix the condition in the"
                    + " Verdict rule field, and save again.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveRuleInvalid", reason);
        }
        String verb = normalizeMethod(method);
        if (!ProbeRequestMethods.supports(verb)) {
            throw new ServiceException("保活请求方式「" + method + "」不受支持：只接受 "
                    + ProbeRequestMethods.labels() + "。请到「登录态账本」该行点击「保活」，"
                    + "在「请求方式」中重新选择后保存。", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveMethodUnsupported", method);
        }
        String template = normalizeTemplate(verb, bodyTemplate);
        if (intervalMinutes != null
                && (intervalMinutes < INTERVAL_FLOOR_MINUTES
                    || intervalMinutes > INTERVAL_CEILING_MINUTES)) {
            throw new ServiceException("Keep-alive interval " + intervalMinutes
                    + " minutes is outside the " + INTERVAL_FLOOR_MINUTES + "~"
                    + INTERVAL_CEILING_MINUTES + " minute range; leave it empty to follow the"
                    + " global setting. On the Login State Ledger, click Keep-alive on this row,"
                    + " set the interval within range, and save again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveIntervalOutOfRange",
                            intervalMinutes, INTERVAL_FLOOR_MINUTES + "~" + INTERVAL_CEILING_MINUTES);
        }
        int effectiveInterval = intervalMinutes != null
                ? intervalMinutes : governanceKeys.keepaliveIntervalMinutes();
        int nonIdempotentFloor = governanceKeys.keepaliveNonIdempotentFloorMinutes();
        if (!ProbeRequestMethods.idempotent(verb) && effectiveInterval < nonIdempotentFloor) {
            // A POST/PUT round repeats a write against the target, so a dense
            // cadence would replay the same action: the floor is a hot key,
            // never a constant here.
            throw new ServiceException("保活请求方式为 " + verb + " 时，核验间隔不能小于 "
                    + nonIdempotentFloor + " 分钟（当前按 " + effectiveInterval + " 分钟执行）："
                    + "每一次保活都会向目标重发同样的写请求，间隔过密可能重复执行该动作。"
                    + "请到「登录态账本」该行点击「保活」，把间隔调到 " + nonIdempotentFloor
                    + " 分钟或更长，或把请求方式改回 GET 后保存。"
                    + "该下限参数为 session.keepalive.non-idempotent-floor-minutes，可在系统设置中调整。",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveIntervalBelowFloor",
                            effectiveInterval, nonIdempotentFloor);
        }
        LoginStateInfo info = loginStateService.get(id);
        // The row's verified flag is a conclusion, not a precondition: a keep-alive
        // round (or a probe) may have parked this row invalid on evidence that later
        // turns out to describe a permission denial rather than a dead session. Turning
        // keep-alive on IS the re-check — the round below replays the stored material
        // and a clean answer restores the row. Only the material itself can block it,
        // and the header assembly below already refuses that with the re-capture remedy.
        if (!enabled) {
            // Closing keeps whatever the operator typed: the same range check
            // above and the same http(s) normalisation as the enable path run
            // first, and only then does the switch clear. Off still means zero
            // outbound traffic - whether the target checks the session stays a
            // question the enable-time double pre-check answers.
            String typed = url == null ? null : url.trim();
            String savedTarget = null;
            if (typed != null && !typed.isEmpty()) {
                savedTarget = ProbeExchangeRunner.normalizedHttpUrl(typed);
                if (savedTarget == null) {
                    throw new ServiceException("Keep-alive address \"" + typed
                            + "\" is not a complete http:// or https:// URL, so it was not saved."
                            + " Open the Login State Ledger, click Keep-alive on this row, enter a"
                            + " target address starting with http:// or https://, and save again.",
                            BizErrorCode.VALIDATION_ERROR)
                            .withMessageKey("sessionState.keepaliveAddressInvalid", typed);
                }
            }
            // An authored rule lands even though the switch stays off: otherwise the
            // operator edits the rule, closes keep-alive, reopens the dialog and sees
            // the old document (the "saved but not stored" failure). A blank payload
            // keeps the stored document instead of overwriting it with the preset,
            // so callers that never send the field cannot wipe a hand-authored rule.
            disable(id, savedTarget, intervalMinutes, verb, template,
                    expiryRule == null || expiryRule.isBlank() ? null : verdictRule.source());
            return;
        }
        String target = ProbeExchangeRunner.normalizedHttpUrl(url);
        if (target == null) {
            target = ProbeExchangeRunner.normalizedHttpUrl(
                    jdbc.queryForObject("SELECT keepalive_url FROM tp_login_state WHERE id = :id",
                            new MapSqlParameterSource("id", id), String.class));
        }
        if (target == null) {
            throw new ServiceException("This row has no keep-alive address yet, so keep-alive cannot be"
                    + " turned on. On the Login State Ledger, click Keep-alive on this row, enter a target"
                    + " address starting with http:// or https://, switch Keep-alive on, and save again.",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveAddressMissing");
        }
        // Header assembly rides the round's single source (missing material
        // refuses here with the re-capture remedy already named there).
        Map<String, String> headers = keepAliveRunner.replayHeaders(info);
        String body = keepAliveRunner.assembleBody(info, verb, template);
        ProbeRequestMethods.applyBodyDefaults(verb, headers);
        Verdict verdict;
        try {
            ProbeExchangeRunner.ExchangeResult withMaterial = runner.run(
                    verb, target, headers, body, governanceKeys.validateTimeoutMs());
            int status = withMaterial.statusCode();
            String location = withMaterial.firstHeader("Location");
            String bodyText = LoginStateBodyShellWindow.text(withMaterial);
            // The rule owns the judgement (one implementation shared with the round
            // and the manual trial); the transport layer only classifies structure.
            verdict = KeepAliveVerdictRule.verdict(verdictRule, status, location, bodyText);
        } catch (IOException transport) {
            verdict = Verdict.FAILED;
        }
        if (verdict == Verdict.FAILED) {
            keepTypedSettings(id, target, intervalMinutes, verb, template, verdictRule);
            parkRefused(id, "保活没有开启：开启前的核验没能连上目标（超时或连接失败）。"
                    + "请确认目标地址可从本系统访问后，在本行「保活」窗口再点一次「保存」。");
            throw new ServiceException("The keep-alive pre-check could not reach the target (timeout or"
                    + " connection failure), so keep-alive stayed off and this row's login status is"
                    + " unchanged. Check that the target is reachable, then turn keep-alive on again; a"
                    + " wrong address can be fixed on the Login State Ledger by clicking Keep-alive on"
                    + " this row.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveTargetUnreachable");
        }
        if (verdict == Verdict.EXPIRED) {
            keepTypedSettings(id, target, intervalMinutes, verb, template, verdictRule);
            parkRefused(id, "保活没有开启：开启前的核验里目标拒绝了当前会话材料（未授权或返回登录页）。"
                    + "请在本行点「重新采集」或在「编辑」中更新会话材料，核验通过后再开启保活。");
            loginStateService.markVerified(id, false);
            throw new ServiceException("保活开启预检被拒：会话材料被目标拒绝（未授权或返回登录页），"
                    + "已拒绝开启并将该行标记为登录失效；请到「登录态账本」该行点击「重新采集」"
                    + "或在「编辑」中更新会话材料，核验通过后重新开启保活。",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveMaterialRejected", id);
        }
        if (verdict == Verdict.UNKNOWN) {
            // Neither rejection nor a usable green: enroll with the counting
            // rhythm already in place; the material-free round proves nothing
            // about protection status for an odd answer.
            allow(id, target, intervalMinutes, verb, template, "UNKNOWN",
                    "预检未能定论（目标返回异常状态或非常规跳转），保活已开启并按失败重试节奏运行；"
                            + "连续异常达到上限会自动暂停保活（不影响登录状态本身）。",
                    verdictRule == null ? null : verdictRule.source());
            return;
        }
        // Second round: the same request shape without any session material -
        // same verb, same body, so the two rounds differ only by the material.
        if (answersPublicly(target, verb, body, verdictRule)) {
            keepTypedSettings(id, target, intervalMinutes, verb, template, verdictRule);
            parkRefused(id, "保活没有开启：该地址不校验登录态（带与不带会话材料的请求都返回正常内容），"
                    + "对它保活无法反映登录是否失效。请改为指向需要登录才能访问的页面或接口后，"
                    + "在本窗口再点一次「保存」。");
            throw new ServiceException("This keep-alive address does not check the login session: the request"
                    + " carrying session material and the request carrying none both returned normal"
                    + " content, so the resource is public and cannot judge keep-alive. Use an address that"
                    + " needs a login (a request without material must answer 401/403 or a login redirect);"
                    + " on the Login State Ledger, click Keep-alive on this row, enter that protected"
                    + " address, switch Keep-alive on, and save again.", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("sessionState.keepaliveTargetPublic");
        }
        // A clean pre-check is fresh proof about this material, so the row heals here:
        // without this, a row parked invalid by an earlier round could never come back
        // through any door (keep-alive off → no round → no way to prove it alive).
        loginStateService.markVerified(id, true);
        allow(id, target, intervalMinutes, verb, template, "VALID",
                "预检通过：目标校验会话材料，保活已开启（该行登录状态已核验为有效）。",
                verdictRule == null ? null : verdictRule.source());
    }

    /**
     * Material-free GET. True only on the hard exemption evidence named by
     * the ruling - a plain 2xx that is not a login shell. Anything else
     * (401/403, login bounce, login shell, odd answer, transport miss)
     * either proves the resource checks the session or proves nothing,
     * and never blocks the enable on its own.
     */
    private boolean answersPublicly(String target, String verb, String body,
                                    KeepAliveVerdictRule.Rule rule) {
        Map<String, String> anonymousHeaders = new java.util.LinkedHashMap<>();
        ProbeRequestMethods.applyBodyDefaults(verb, anonymousHeaders);
        ProbeExchangeRunner.ExchangeResult anonymous;
        try {
            anonymous = runner.run(verb, target, anonymousHeaders, body,
                    governanceKeys.validateTimeoutMs());
        } catch (IOException transport) {
            return false;
        }
        // Business codes count here too: a 200 whose envelope says 401 does prove the
        // resource checks the session, so it must never be read as "public".
        int anonymousStatus = anonymous.statusCode();
        String anonymousLocation = anonymous.firstHeader("Location");
        String anonymousBody = LoginStateBodyShellWindow.text(anonymous);
        // Same rule as the material round: any rule hit (or a hard 401/403/redirect)
        // proves the resource checks the session, so it is never "public".
        if (KeepAliveVerdictRule.expired(rule, anonymousStatus, anonymousLocation, anonymousBody)
                || KeepAliveVerdictRule.envelopeDenial(anonymousBody)
                || ProbeExchangeRunner.verdictOf(anonymousStatus, anonymousLocation)
                        == Verdict.EXPIRED) {
            return false;
        }
        return ProbeExchangeRunner.verdictOf(anonymousStatus, anonymousLocation)
                        == Verdict.VALID
                && !ProbeExchangeRunner.looksLikeLoginShell(anonymousBody);
    }

    private void allow(long id, String target, Integer intervalMinutes, String method,
                       String bodyTemplate, String stamp, String note) {
        allow(id, target, intervalMinutes, method, bodyTemplate, stamp, note, null);
    }

    private void allow(long id, String target, Integer intervalMinutes, String method,
                       String bodyTemplate, String stamp, String note, String expiryRule) {
        // Turning keep-alive on after a clean pre-check is also the operator's repair
        // action for a row parked invalid by an earlier wrong verdict: the fresh evidence
        jdbc.update("UPDATE tp_login_state SET keepalive_enabled = 1,"
                        + " status = CASE WHEN :stamp = 'VALID' THEN 1 ELSE status END,"
                        + " keepalive_url = :url,"
                        + " keepalive_interval_minutes = :iv, keepalive_method = :method,"
                        + " keepalive_body_template = :body, keepalive_fail_streak = 0,"
                        + " keepalive_stop_reason = NULL, last_keepalive_at = now(),"
                        + " last_keepalive_verdict = :stamp, keepalive_expiry_rule = :rule::jsonb,"
                        + " updated_at = now() WHERE id = :id",
                new MapSqlParameterSource("id", id)
                        .addValue("url", target)
                        .addValue("iv", intervalMinutes)
                        .addValue("method", method)
                        .addValue("body", bodyTemplate)
                        .addValue("stamp", stamp)
                        .addValue("rule", expiryRule == null || expiryRule.isBlank()
                                ? governanceKeys.keepaliveDefaultExpiryRule() : expiryRule));
        trail.step(trail.newRunToken(), String.valueOf(id),
                "保活已开启（预检完成）", note);
    }

    /**
     * Keeps what the operator typed even when the switch cannot be turned on: the
     * address, verb, body template and verdict rule are configuration, not traffic,
     * so a refused pre-check must never throw the form away (the complaint that made
     */
    private void keepTypedSettings(long id, String target, Integer intervalMinutes, String verb,
                                   String bodyTemplate, KeepAliveVerdictRule.Rule rule) {
        disable(id, target, intervalMinutes, verb, bodyTemplate,
                rule == null ? null : rule.source());
    }

    /**
     * A refused enable leaves a durable trace on the row itself: the ledger
     * cell reads keepalive_stop_reason and shows the cause, the literal repair
     * path and the re-enable action (R63). The operator's free-text remark is
     * never overwritten by machine wording — the stop reason owns the refusal,
     * the remark belongs to the person who registered the row.
     */
    private void parkRefused(long id, String reason) {
        jdbc.update("UPDATE tp_login_state SET keepalive_enabled = 0, keepalive_stop_reason = :reason,"
                        + " keepalive_fail_streak = 0, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("reason", reason));
    }

    /**
     * Manual flip-off: no traffic, the switch and any old stop reason clear.
     * A typed address (already normalised) and interval land first so closing
     * the switch never silently drops what the operator just entered. The
     * verdict rule joins the same single UPDATE: {@code null} means the caller
     * authored no rule, so the stored document is preserved untouched.
     */
    private void disable(long id, String target, Integer intervalMinutes,
                         String method, String bodyTemplate, String ruleJson) {
        Integer current = jdbc.queryForObject(
                "SELECT keepalive_enabled FROM tp_login_state WHERE id = :id",
                new MapSqlParameterSource("id", id), Integer.class);
        MapSqlParameterSource params = new MapSqlParameterSource("id", id);
        StringBuilder sql = new StringBuilder("UPDATE tp_login_state SET keepalive_enabled = 0,"
                + " keepalive_stop_reason = NULL, updated_at = now()");
        if (target != null) {
            sql.append(", keepalive_url = :url");
            params.addValue("url", target);
        }
        if (target != null || intervalMinutes != null) {
            sql.append(", keepalive_interval_minutes = :iv");
            params.addValue("iv", intervalMinutes);
        }
        // The request shape is saved while the switch is off as well: closing
        // the switch must never drop what the operator just selected or typed.
        sql.append(", keepalive_method = :method, keepalive_body_template = :body");
        params.addValue("method", method);
        params.addValue("body", bodyTemplate);
        if (ruleJson != null) {
            sql.append(", keepalive_expiry_rule = :rule::jsonb");
            params.addValue("rule", ruleJson);
        }
        sql.append(" WHERE id = :id");
        jdbc.update(sql.toString(), params);
        if (current != null && current == 1) {
            trail.step(trail.newRunToken(), String.valueOf(id),
                    "保活已人工关闭",
                    "用户手动关闭该行保活，调度器不再对其外发请求；此前的自动停止原因已清除，"
                            + "重新开启时将重新执行预检。");
        }
    }

    /**
     * Verb normalisation only: the accepted family belongs to the "test now"
     * door's single whitelist, which the send path consults. A blank field
     * falls back to the historical GET, so an omitted field changes nothing.
     */
    private static String normalizeMethod(String method) {
        if (method == null || method.isBlank()) {
            return "GET";
        }
        return method.strip().toUpperCase(java.util.Locale.ROOT);
    }

    /** A GET round carries no body, so only non-GET verbs keep the template. */
    private static String normalizeTemplate(String verb, String bodyTemplate) {
        if ("GET".equals(verb) || bodyTemplate == null || bodyTemplate.isBlank()) {
            return null;
        }
        return bodyTemplate;
    }
}
