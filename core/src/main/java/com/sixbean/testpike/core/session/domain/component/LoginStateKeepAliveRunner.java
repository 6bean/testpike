package com.sixbean.testpike.core.session.domain.component;

import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.events.domain.component.ProbeRequestMethods;
import com.sixbean.testpike.core.events.domain.component.ProbeTrailRecorder;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.session.api.dto.LoginStateInfo;
import com.sixbean.testpike.core.session.domain.service.LoginStateProbeService.Verdict;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keep-alive round for the login-state ledger.
 *
 * <p>A periodic round driven by the row's request shape (verb plus body
 * template, GET and no body by default) with the row's vault material keeps
 * idle-timeout (sliding expiry) sessions alive. The round only owns
 * selection, pacing and circuit bookkeeping - every judgement, header
 * assembly and verified writeback rides the existing single sources
 * (ProbeExchangeRunner.verdictOf/looksLikeLoginShell,
 * SessionStateSupport.vaultReplayHeaders/extraAuthHeaders,
 * LoginStateService.markVerified).
 *
 * <p>Scenario-matrix behaviour pinned by the design ruling:
 * <ul>
 * <li>VALID - verified stamp refreshed, streak cleared;</li>
 * <li>EXPIRED (401/403, 3xx onto a login page, or a 2xx login shell) -
 * double stop: the row is marked verified-invalid AND the per-row
 * keep-alive switch flips itself off with a named stop reason;</li>
 * <li>UNKNOWN/FAILED share the counting channel only: they never void
 * the login state (unreachable is not rejection evidence), they grow
 * the streak, back off exponentially (2x the interval, capped at 4x)
 * and park the keep-alive - not the session - once the bound is hit;</li>
 * <li>rows past their absolute expiry (expires_at) or manually
 * disabled are skipped by the selection predicate with zero outbound
 * requests - no amount of polling rescues a hard exp;</li>
 * <li>plain rounds write exactly one frame to the event ledger (kind
 * login-state-keepalive) so the execution history shows the row's real
 * cadence — before this, a healthy round wrote nothing and the only visible
 * "history" belonged to manual trials, which read as "the 30-minute
 * schedule never ran"; stop transitions keep their dedicated frame;</li>
 * </ul>
 *
 * <p>Rotation write-back, automatic re-login and response-content
 * assertions are explicitly out of scope. The business bean is
 * unconditional by construction (the scheduling switch lives in the
 * shell bean only - injected beans must not carry the cron gate).
 */
@Component
public class LoginStateKeepAliveRunner {

    /** Kind token inside the shared event ledger for keep-alive frames. */
    public static final String EVENT_JOB_KIND = "login-state-keepalive";

    private static final Logger log = LoggerFactory.getLogger(LoginStateKeepAliveRunner.class);

    /** Shell of the body text inspected for login-shell markers. */

    /**
     * Due rows: enabled and verified, not absolutely expired, and past
     * (or never stamped for) their effective window =
     * interval(row override else global) * backoff multiplier
     * (1 &lt;&lt; min(streak, 2), i.e. 1x/2x/4x cap) plus a deterministic
     * id-phase jitter (&lt;60s) so a fleet of rows does not fire in one
     * lockstep burst each tick.
     */
    private static final String DUE_SQL =
            "SELECT id, keepalive_url, keepalive_fail_streak, keepalive_method, keepalive_body_template,"
                    + " keepalive_expiry_rule::text AS keepalive_expiry_rule "
                    + "FROM tp_login_state "
                    + "WHERE keepalive_enabled = 1 AND status = 1 "
                    + "AND (expires_at IS NULL OR expires_at > now()) "
                    + "AND (last_keepalive_at IS NULL OR last_keepalive_at "
                    + "  + make_interval(mins => (GREATEST(COALESCE(keepalive_interval_minutes, :gi),"
                    + "      CASE WHEN COALESCE(keepalive_method, 'GET') = 'GET' THEN 0 ELSE :floor END)"
                    + "      * LEAST(4, 1 << LEAST(COALESCE(keepalive_fail_streak, 0), 2)))::int) "
                    + "  + make_interval(secs => (id % 60)::int) <= now()) "
                    + "ORDER BY id LIMIT :cap";

    private final NamedParameterJdbcTemplate jdbc;
    private final SessionGovernanceKeys governanceKeys;
    private final LoginStateService loginStateService;
    private final SessionStateSupport sessionStateSupport;
    private final ProbeExchangeRunner runner;
    private final ProbeTrailRecorder trail;

    public LoginStateKeepAliveRunner(NamedParameterJdbcTemplate jdbc,
                                     SessionGovernanceKeys governanceKeys,
                                     LoginStateService loginStateService,
                                     SessionStateSupport sessionStateSupport,
                                     ProbeExchangeRunner runner,
                                     TaskEventWriter events) {
        this.jdbc = jdbc;
        this.governanceKeys = governanceKeys;
        this.loginStateService = loginStateService;
        this.sessionStateSupport = sessionStateSupport;
        this.runner = runner;
        this.trail = new ProbeTrailRecorder(events, EVENT_JOB_KIND, runner);
    }

    /**
     * One scheduler round. Returns the number of rows probed (0 when the
     * global hot switch parks the round). Business entry shared by the
     * cron shell and the tests, same shape as the retention sweeper.
     */
    public int runRound() {
        if (!governanceKeys.keepaliveEnabled()) {
            return 0;
        }
        int globalInterval = governanceKeys.keepaliveIntervalMinutes();
        MapSqlParameterSource params = new MapSqlParameterSource("gi", globalInterval)
                .addValue("cap", governanceKeys.keepaliveMaxPerTick())
                .addValue("floor", governanceKeys.keepaliveNonIdempotentFloorMinutes());
        List<Map<String, Object>> due = jdbc.queryForList(DUE_SQL, params);
        for (Map<String, Object> row : due) {
            long id = ((Number) row.get("id")).longValue();
            Object url = row.get("keepalive_url");
            int streak = ((Number) row.get("keepalive_fail_streak")).intValue();
            Object method = row.get("keepalive_method");
            Object body = row.get("keepalive_body_template");
            Object expiryRule = row.get("keepalive_expiry_rule");
            try {
                keepAliveOne(id, url == null ? null : String.valueOf(url), streak,
                        method == null ? "GET" : String.valueOf(method),
                        body == null ? null : String.valueOf(body),
                        expiryRule == null ? null : String.valueOf(expiryRule));
            } catch (RuntimeException broken) {
                // One bad row must not sink the round; the counting channel
                // records the miss exactly like a transport failure.
                log.warn("Login-state keep-alive row failed in isolation (id={}): {}", id, broken.getMessage());
                applyCounting(id, Verdict.FAILED, streak, null, null, null, null,
                        "单行执行异常：" + broken.getMessage()); // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
            }
        }
        return due.size();
    }

    private void keepAliveOne(long id, String rawUrl, int streak, String method, String bodyTemplate,
                              String expiryRule) {
        String verb = ProbeRequestMethods.normalize(method, "GET");
        if (!ProbeRequestMethods.supports(verb)) {
            // A verb outside the shared family can never produce a verdict, so
            // retrying would only repeat a certain failure: park the switch and
            // name both the offending value and the place to fix it.
            parkWithReason(id, "保活请求方式「" + method + "」不受支持（只接受 "
                    + ProbeRequestMethods.labels() + "），本轮未发出任何请求，保活已暂停；"
                    + "请到「登录态账本」该行点击「保活」，在「请求方式」中重新选择后保存，"
                    + "再重新开启保活。");
            return;
        }
        String url = ProbeExchangeRunner.normalizedHttpUrl(rawUrl);
        if (url == null) {
            // Unusable address: no outbound request, rides the counting
            // channel (D1 - an address problem is not rejection evidence).
            applyCounting(id, Verdict.FAILED, streak, rawUrl, verb, null, null,
                    "目标地址为空或不是完整的 http(s) 地址，本轮未发出请求。"); // no-cjk-keep: legacy core trail wording, locale sweep pending
            return;
        }
        LoginStateInfo info = loginStateService.get(id);
        Map<String, String> headers;
        try {
            headers = replayHeaders(info);
        } catch (RuntimeException unusable) {
            // Material assembly failed locally: nothing was sent, so this
            // is the same counting channel as a transport failure.
            applyCounting(id, Verdict.FAILED, streak, url, verb, null, null,
                    "保险库会话材料无法装配，本轮未发出请求：" + unusable.getMessage()); // no-cjk-keep: legacy core trail wording, locale sweep pending
            return;
        }
        String body;
        try {
            body = assembleBody(info, verb, bodyTemplate);
        } catch (RuntimeException unresolved) {
            // A reference the vault cannot resolve is a configuration problem,
            // not rejection evidence: nothing was sent, the login state stays
            // untouched, and the remedy path is named.
            parkWithReason(id, "保活请求体模板无法装配：" + unresolved.getMessage() // no-cjk-keep: legacy core remedy wording, locale sweep pending
                    + " 本轮未发出任何请求，保活已暂停；请到「登录态账本」该行点击「保活」，"
                    + "修正「请求体模板」中的占位引用后重新开启。");
            return;
        }
        ProbeRequestMethods.applyBodyDefaults(verb, headers);
        Verdict verdict;
        Integer answeredStatus = null;
        Long answeredMillis = null;
        String why = null;
        try {
            ProbeExchangeRunner.ExchangeResult result = runner.run(
                    verb, url, headers, body, governanceKeys.validateTimeoutMs());
            answeredStatus = result.statusCode();
            answeredMillis = result.elapsedMillis();
            String answeredLocation = result.firstHeader("Location");
            String answeredBody = LoginStateBodyShellWindow.text(result);
            KeepAliveVerdictRule.Rule verdictRule;
            try {
                verdictRule = KeepAliveVerdictRule.parse(effectiveRuleDocument(expiryRule));
            } catch (com.sixbean.testpike.common.exception.ServiceException unusableRule) {
                // A rule the row cannot use is a configuration problem, not rejection
                // evidence: park with the offending reason and send nothing further.
                parkWithReason(id, "判活规则无法使用：" + unusableRule.getMessage() // no-cjk-keep: legacy core remedy wording, locale sweep pending
                        + " 本轮未据此判定登录状态；请到「登录态账本」该行点击「保活」，"
                        + "修正「判活规则」后重新开启。");
                return;
            }
            // One judgement shared by every face (round / enable pre-check / trial):
            // the rule owns it, and the shipped preset covers transport refusal plus
            // the target's own expiry wording.
            verdict = KeepAliveVerdictRule.verdict(verdictRule, answeredStatus,
                    answeredLocation, answeredBody);
            if (verdict == Verdict.EXPIRED) {
                String hit = KeepAliveVerdictRule.matchedRowLabel(verdictRule, answeredStatus,
                        answeredLocation, answeredBody);
                if (!hit.isEmpty()) {
                    why = "命中判活规则：" + hit; // no-cjk-keep: internal rule label, localized at read time by the screen
                }
            }
        } catch (IOException transport) {
            verdict = Verdict.FAILED;
            why = "请求未能送达目标：" + transport.getMessage(); // no-cjk-keep: legacy core remedy wording, locale sweep pending
        }
        if (verdict == Verdict.VALID) {
            loginStateService.markVerified(id, true);
            jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                            + " last_keepalive_verdict = 'VALID', keepalive_fail_streak = 0,"
                            + " keepalive_stop_reason = NULL, updated_at = now() WHERE id = :id",
                    new MapSqlParameterSource("id", id));
            recordRound(trail.newRunToken(), id, url, verb, Verdict.VALID, answeredStatus,
                    answeredMillis, null,
                    "登录态有效：目标在本次保活请求里接受了会话材料。"); // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
            return;
        }
        if (verdict == Verdict.EXPIRED) {
            // One rejected answer is evidence, not a verdict: the target may deny this
            // particular resource (permission) while the session itself is still alive,
            // and a transient hop can produce the same shape. Count first; only a run of
            // consecutive rejections reaching the bound flips the row dead and parks the
            // switch. Before that the row keeps polling and says so.
            int rejectStreak = streak + 1;
            if (rejectStreak < governanceKeys.keepaliveMaxFailStreak()) {
                jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                                + " last_keepalive_verdict = 'EXPIRED',"
                                + " keepalive_fail_streak = :next, updated_at = now() WHERE id = :id",
                        new MapSqlParameterSource("id", id).addValue("next", rejectStreak));
                trail.step(trail.newRunToken(), String.valueOf(id),
                        "保活探测本轮被目标拒绝，仍在观察（连续 " + rejectStreak + " 轮）", // no-cjk-keep: legacy core trail wording, locale sweep pending
                        (why == null ? "" : why + "；") // no-cjk-keep: punctuation of the core trail sentence
                                + "连续 " + rejectStreak + " 轮被拒达到上限后才会置失效并暂停保活；" // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
                                + "若目标对该资源另有权限控制，可在「保活」窗口把判定规则改成只认传输层证据。");
                return;
            }
            // Double stop: the shared verified door flips the row invalid
            // (all five consumption gates follow), the per-row switch
            // parks itself so polling a dead session stays pointless.
            loginStateService.markVerified(id, false);
            String reason = "保活探测被目标拒绝（" + Verdict.EXPIRED.human()
                    + (why == null ? "" : "；" + why) // no-cjk-keep: punctuation of the core trail sentence
                    + "），该行已标记为登录失效，保活已自动暂停；请到「登录态账本」该行"
                    + "点「重新采集」或在「编辑」中更新会话材料，核验通过后重新开启保活。";
            jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                            + " last_keepalive_verdict = 'EXPIRED', keepalive_enabled = 0,"
                            + " keepalive_stop_reason = :reason, updated_at = now() WHERE id = :id",
                    new MapSqlParameterSource("id", id).addValue("reason", reason));
            trail.step(trail.newRunToken(), String.valueOf(id),
                    "保活熔断：目标拒绝会话材料，已置失效并停止保活", reason);
            return;
        }
        applyCounting(id, verdict, streak, url, verb, answeredStatus, answeredMillis, why);
    }

    /**
     * Fills a stored body template from the vault for a body-carrying verb.
     * GET answers null (protocol semantics: a stored template is dropped, not
     * sent). The returned plaintext is in-flight only and is never logged.
     */
    public String assembleBody(LoginStateInfo info, String method, String bodyTemplate) {
        String verb = ProbeRequestMethods.normalize(method, "GET");
        if (!ProbeRequestMethods.carriesBody(verb) || bodyTemplate == null || bodyTemplate.isBlank()) {
            return null;
        }
        return sessionStateSupport.materialiseTemplate(info.projectId(), bodyTemplate);
    }

    /**
     * Configuration stop: the row cannot produce a verdict until the operator
     * fixes what it points at, so policing it by polling is pointless. Nothing
     * was sent, the login status is never touched, and the switch parks itself
     * with the cause and the place to fix it.
     */
    private void parkWithReason(long id, String reason) {
        jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                        + " last_keepalive_verdict = 'FAILED', keepalive_enabled = 0,"
                        + " keepalive_stop_reason = :reason, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("reason", reason));
        trail.step(trail.newRunToken(), String.valueOf(id),
                "保活已暂停：请求配置无法执行", reason);
    }

    /**
     * UNKNOWN/FAILED counting channel: streak +1, exponential backoff via
     * the due-window multiplier (capped at 4x), and once the bound is hit
     * the keep-alive parks itself WITHOUT touching the verified status
     * (self-adjudication D1: unreachable is never treated as rejected).
     * Every round lands one frame so the execution history shows the real
     * cadence, not just the stop transitions.
     */
    private void applyCounting(long id, Verdict verdict, int streak, String url, String verb,
                               Integer status, Long elapsedMillis, String why) {
        int nextStreak = streak + 1;
        // One run token per round: the round's verdict frame and the bound-hit
        // transition frame (if any) belong to the same history row.
        String roundToken = trail.newRunToken();
        recordRound(roundToken, id, url, verb, verdict, status, elapsedMillis, why, null);
        MapSqlParameterSource params = new MapSqlParameterSource("id", id)
                .addValue("v", verdict.name())
                .addValue("next", nextStreak);
        if (nextStreak >= governanceKeys.keepaliveMaxFailStreak()) {
            String reason = "目标连续 " + nextStreak + " 轮不可达或返回异常状态，保活已自动暂停" // no-cjk-keep: legacy core remedy wording, locale sweep pending
                    + "（登录状态本身未受影响，仍保持有效）；请确认目标系统可用后，"
                    + "到「登录态账本」该行重新开启保活。";
            params.addValue("reason", reason);
            jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                            + " last_keepalive_verdict = :v, keepalive_fail_streak = :next,"
                            + " keepalive_enabled = 0, keepalive_stop_reason = :reason,"
                            + " updated_at = now() WHERE id = :id", params);
            trail.step(roundToken, String.valueOf(id),
                    "保活熔断：连续异常达到上限，仅停止保活", reason);
            return;
        }
        jdbc.update("UPDATE tp_login_state SET last_keepalive_at = now(),"
                        + " last_keepalive_verdict = :v, keepalive_fail_streak = :next,"
                        + " updated_at = now() WHERE id = :id", params);
    }

    /**
     * One frame per round in the keep-alive trail (R67 visibility): the history
     * list of the ledger row therefore shows every scheduled round at the real
     * cadence — one round = one run row. Stop transitions carry the cause in
     * their own frame, so this is skipped there to keep one frame per round.
     */
    private void recordRound(String runToken, long id, String url, String verb, Verdict verdict,
                             Integer status, Long elapsedMillis, String why, String note) {
        String summary = switch (verdict) {
            case VALID -> "保活探测：目标接受，登录态有效"; // no-cjk-keep: legacy core trail wording, locale sweep pending
            case EXPIRED -> "保活探测：判定登录态失效"; // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
            case UNKNOWN -> "保活探测：本轮结果需人工确认"; // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
            case FAILED -> "保活探测：本轮未能完成"; // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
        };
        StringBuilder detail = new StringBuilder();
        if (url != null && !url.isBlank()) {
            detail.append("目标地址：").append(url); // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
        }
        if (verb != null && !verb.isBlank()) {
            detail.append(detail.length() == 0 ? "" : "\n").append("请求方式：").append(verb); // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
        }
        if (status != null) {
            detail.append("\n").append("响应状态：HTTP ").append(status) // no-cjk-keep: user-facing wording kept in the core trail, locale sweep pending
                    .append(elapsedMillis == null ? "" : " · " + elapsedMillis + "ms");
        }
        if (why != null && !why.isBlank()) {
            detail.append("\n").append(why);
        }
        if (note != null && !note.isBlank()) {
            detail.append("\n").append(note);
        }
        trail.step(runToken, String.valueOf(id), summary, detail.toString());
    }

    /**
     * Effective rule document for one row: blank follows the hot default; a row
     * still carrying a shipped preset follows the CURRENT preset (so a preset
     * upgrade reaches rows the enable door stamped earlier); anything else is the
     * operator's document and is used verbatim.
     */
    private String effectiveRuleDocument(String storedRule) {
        String fallback = governanceKeys.keepaliveDefaultExpiryRule();
        if (storedRule == null || storedRule.isBlank()) {
            return fallback;
        }
        try {
            return KeepAliveVerdictRule.looksLikeShippedPreset(KeepAliveVerdictRule.parse(storedRule))
                    ? fallback : storedRule;
        } catch (RuntimeException unreadable) {
            // Keep the document as-is: the parse below refuses it with the named row.
            return storedRule;
        }
    }

    /**
     * Replay headers for one ledger row, riding the vault single sources
     * (kind grammar + combined-session refs). Keep-alive requires vault
     * material: the legacy bucket-only rows have no periodic-traffic
     * story here and fail into the counting channel with the remedy
     * wording, matching the enable-time pre-check promise of the ruling.
     */
    public Map<String, String> replayHeaders(LoginStateInfo info) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (info.credentialId() != null) {
            String revealed = sessionStateSupport.revealStateValueForVerification(info.projectId(), info.stateName());
            if (revealed != null && !revealed.isBlank()) {
                headers.putAll(sessionStateSupport.vaultReplayHeaders(
                        info.kind(), info.stateName(), revealed));
            }
        }
        if (headers.isEmpty()) {
            throw new com.sixbean.testpike.common.exception.ServiceException(
                    "登录态「" + info.stateName() + "」的保险库里没有可用的会话材料，无法保活；"
                            + "请到「登录态账本」该行重新采集或编辑补录材料后再开启。",
                    com.sixbean.testpike.common.exception.BizErrorCode.VALIDATION_ERROR);
        }
        if (info.extraAuthRefs() != null && !info.extraAuthRefs().isEmpty()) {
            headers.putAll(sessionStateSupport.extraAuthHeaders(
                    info.projectId(), info.kind(), info.extraAuthRefs()));
        }
        return headers;
    }
}
