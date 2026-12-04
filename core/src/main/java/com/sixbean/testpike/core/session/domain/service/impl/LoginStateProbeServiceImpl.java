package com.sixbean.testpike.core.session.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.events.domain.component.ProbeRequestMethods;
import com.sixbean.testpike.core.events.domain.component.ProbeTrailRecorder;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.domain.component.StorageRouter;
import com.sixbean.testpike.core.session.api.dto.LoginStateInfo;
import com.sixbean.testpike.core.session.domain.component.KeepAliveVerdictRule;
import com.sixbean.testpike.core.session.domain.component.LoginStateBodyShellWindow;
import com.sixbean.testpike.core.session.domain.component.SessionStateSupport;
import com.sixbean.testpike.core.session.domain.service.LoginStateProbeService;
import com.sixbean.testpike.core.session.domain.service.LoginStateService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ledger-row session replay against one target origin, fully echoed to the
 * process-event tail (see LoginStateProbeService for the contract).
 *
 * <p>Red lines held: snapshot values are NEVER printed (names and lengths
 * only), the redirect-free transport keeps login bounces observable, the
 * verified stamp moves only on a 2xx answer, and a stale row fails loudly
 * instead of silently reporting.
 */
@Service
public class LoginStateProbeServiceImpl implements LoginStateProbeService {

    /** Kind token inside the shared event ledger. */
    public static final String EVENT_JOB_KIND = "login-state-probe";

    private static final String BUNDLE = "locales.session-probe";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String TIMEOUT_KEY = "session.probe.timeout-ms";
    private static final int TIMEOUT_DEFAULT_MS = 10000;

    private final LoginStateService loginStateService;
    private final StorageRouter storageRouter;
    private final SessionStateSupport sessionStateSupport;
    private final com.sixbean.testpike.core.session.domain.component.SessionGovernanceKeys governanceKeys;
    private final ProbeTrailRecorder trail;
    private final ProbeExchangeRunner runner;
    private final ConfigService configService;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LoginStateProbeServiceImpl(LoginStateService loginStateService, StorageRouter storageRouter,
                                      SessionStateSupport sessionStateSupport,
                                      com.sixbean.testpike.core.session.domain.component.SessionGovernanceKeys governanceKeys,
                                      TaskEventWriter events, ProbeExchangeRunner runner,
                                      ConfigService configService, NamedParameterJdbcTemplate jdbc) {
        this.loginStateService = loginStateService;
        this.storageRouter = storageRouter;
        this.sessionStateSupport = sessionStateSupport;
        this.governanceKeys = governanceKeys;
        this.trail = new ProbeTrailRecorder(events, EVENT_JOB_KIND, runner);
        this.runner = runner;
        this.configService = configService;
        this.jdbc = jdbc;
    }

    @Override
    public ProbeResult probe(long id, String targetUrl) {
        return probe(id, targetUrl, null, null, null);
    }

    /** Accepted request shapes for the probe door (same whitelist family as the vault test door). */
    static final java.util.Set<String> PROBE_METHODS = ProbeRequestMethods.SUPPORTED_SET;

    @Override
    public ProbeResult probe(long id, String targetUrl, String method, String bodyTemplate) {
        return probe(id, targetUrl, method, bodyTemplate, null);
    }

    @Override
    public ProbeResult probe(long id, String targetUrl, String method, String bodyTemplate,
                             String expiryRule) {
        LoginStateInfo info = loginStateService.get(id);
        String token = trail.newRunToken();
        String ref = String.valueOf(id);
        String verb = ProbeRequestMethods.normalize(method, "GET");
        if (!ProbeRequestMethods.supports(verb)) {
            return fail(token, ref, text("probe.refusal.method.title"),
                    text("probe.refusal.method.detail", method));
        }
        String declaredExpiry = info.expiresAt() == null
                ? text("probe.meta.undeclared") : info.expiresAt().format(TS);
        String lastVerified = info.lastVerifiedAt() == null
                ? text("probe.meta.never") : info.lastVerifiedAt().format(TS);
        trail.step(token, ref, text("probe.begin.title", info.stateName(), info.kind()),
                text("probe.begin.detail", String.valueOf(info.projectId()), info.kind(),
                        declaredExpiry, lastVerified));

        String url = ProbeExchangeRunner.normalizedHttpUrl(targetUrl);
        String urlSource = text("probe.source.page");
        if (targetUrl != null && !targetUrl.isBlank() && url == null) {
            return fail(token, ref, text("probe.refusal.url.title"),
                    text("probe.refusal.url.detail", targetUrl));
        }
        if (url == null) {
            url = firstHttpOrigin(info.scopeOrigins());
            urlSource = text("probe.source.scopeFirst");
        }
        if (url == null) {
            return fail(token, ref, text("probe.refusal.target.title"),
                    text("probe.refusal.target.detail"));
        }
        String originScope = info.scopeOrigins() == null || info.scopeOrigins().isEmpty()
                ? text("probe.meta.originNone") : String.join(", ", info.scopeOrigins());
        trail.step(token, ref, text("probe.target.title", url),
                text("probe.target.detail", urlSource, originScope));

        // Request-body template (11-19 user command): GET never carries a body
        // (protocol semantics, same treatment as the vault test door — hint
        // on the trail, body dropped, nothing else changes). Placeholders are
        // counted through the shared injector grammar; the SEND-time fill goes
        // through the same vault materialisation as combined headers, and the
        // trail only ever echoes the template source with placeholders intact.
        String bodyTemplateSource = bodyTemplate == null ? "" : bodyTemplate;
        if (!ProbeRequestMethods.carriesBody(verb) && !bodyTemplateSource.isEmpty()) {
            trail.step(token, ref, text("probe.bodyHint.title"), text("probe.bodyHint.detail"));
            bodyTemplateSource = "";
        }
        int bodyReferences = 0;
        for (String credKey : com.sixbean.testpike.core.credential.domain.component.CredPlaceholderInjector
                .extractCredReferenceKeys(bodyTemplateSource)) {
            bodyReferences += com.sixbean.testpike.core.credential.domain.component.CredPlaceholderInjector
                    .countReferencesTo(bodyTemplateSource, credKey);
        }
        String bodyToSend = null;
        if (!bodyTemplateSource.isEmpty()) {
            try {
                bodyToSend = sessionStateSupport.materialiseTemplate(info.projectId(), bodyTemplateSource);
            } catch (ServiceException unresolved) {
                return fail(token, ref, text("probe.refusal.body.title"), unresolved.getMessage());
            }
        }

        // Material loading : the vault is the primary source because
        // both write channels (manual registration and capture commit) store
        // their material there; the bucket object is only a legacy
        // compatibility read point and is consulted when no vault value
        // exists. A row with neither source fails with the remedy path named.
        Map<String, String> headers = new LinkedHashMap<>();
        String materialSource = null;
        if (info.credentialId() != null) {
            // Verification-purpose read: this door exists to re-check material, so a
            // row parked invalid by an earlier verdict must still be testable (status
            // is a conclusion, not a precondition). Consumption paths keep the strict
            // resolver.
            String revealed = sessionStateSupport.revealStateValueForVerification(
                    info.projectId(), info.stateName());
            if (revealed != null && !revealed.isBlank()) {
                try {
                    headers.putAll(sessionStateSupport.vaultReplayHeaders(
                            info.kind(), info.stateName(), revealed));
                    materialSource = text("probe.source.vault", info.credKey());
                } catch (ServiceException unusable) {
                    return fail(token, ref, text("probe.refusal.material.title"), unusable.getMessage());
                }
            }
        }
        if (materialSource == null) {
            if (info.stateObjectKey() == null || info.stateObjectKey().isBlank()) {
                return fail(token, ref, text("probe.refusal.noMaterial.title"),
                        text("probe.refusal.noMaterial.detail", info.stateName()));
            }
            byte[] rawState;
            try {
                rawState = storageRouter.systemProvider().get(info.stateObjectKey());
            } catch (RuntimeException unreadable) {
                return fail(token, ref, text("probe.refusal.snapshotRead.title"),
                        text("probe.refusal.snapshotRead.detail", unreadable.getMessage()));
            }
            try {
                buildAuthHeaders(info.kind(), rawState, headers);
            } catch (ServiceException malformed) {
                return fail(token, ref, text("probe.refusal.snapshotMalformed.title"), malformed.getMessage());
            }
            materialSource = text("probe.source.bucket");
        }
        trail.step(token, ref, text("probe.material.title", materialSource),
                text("probe.material.detail", info.kind()));

        // dispatch assembly: the combined-session refs ride AFTER the
        // kind primary header, each value decrypted from the vault at this
        // instant (audited single door). These rows are secret material no
        // matter their header names, so they join the mask+seal set and the
        // plaintext never reaches the event-stream body.
        java.util.Set<String> extraSecretNames = java.util.Set.of();
        if (info.extraAuthRefs() != null && !info.extraAuthRefs().isEmpty()) {
            try {
                Map<String, String> extras = sessionStateSupport.extraAuthHeaders(
                        info.projectId(), info.kind(), info.extraAuthRefs());
                headers.putAll(extras);
                extraSecretNames = extras.keySet().stream()
                        .map(name -> name.toLowerCase(java.util.Locale.ROOT))
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
                trail.step(token, ref, text("probe.headers.title", String.valueOf(extras.size())),
                        text("probe.headers.detail", String.join(", ", extras.keySet())));
            } catch (ServiceException unresolved) {
                return fail(token, ref, text("probe.refusal.headers.title"), unresolved.getMessage());
            }
        }

        // Same protocol default as the vault test door: body-carrying verbs
        // ride JSON (a user-registered Content-Type combined header wins).
        ProbeRequestMethods.applyBodyDefaults(verb, headers);

        ProbeExchangeRunner.TrailPiece requestTrail = runner.renderRequestTrail(verb, url, headers, extraSecretNames);
        String requestDetail = requestTrail.text()
                + (bodyTemplateSource.isEmpty() ? ""
                        : text("probe.request.bodyHeader", String.valueOf(bodyReferences)) + bodyTemplateSource)
                + text("probe.request.redirectNote");
        trail.step(token, ref, text("probe.request.title", verb, url), requestDetail, requestTrail.sealed());

        int timeoutMs = timeoutMs();
        ProbeExchangeRunner.ExchangeResult result;
        try {
            result = runner.run(verb, url, headers, bodyToSend, timeoutMs);
        } catch (IOException transport) {
            trail.transportError(token, ref, verb + " " + url, transport, timeoutMs);
            return closed(token, ref, Verdict.FAILED);
        }

        String location = result.firstHeader("Location");
        String answeredBody = LoginStateBodyShellWindow.text(result);
        // Echo the full exchange frame first; the verdict itself comes from the one
        // shared rule judgement so the trial, the enable pre-check and the scheduled
        // round can never disagree (the trial used to read the wire only and answered
        // VALID for an envelope that said the token had expired).
        trail.responseStepAndVerdict(token, ref, result);
        KeepAliveVerdictRule.Rule verdictRule;
        try {
            verdictRule = KeepAliveVerdictRule.parse(effectiveRuleDocument(info, expiryRule));
        } catch (ServiceException unusableRule) {
            return fail(token, ref, text("probe.refusal.rule.title"), unusableRule.getMessage());
        }
        Verdict verdict = KeepAliveVerdictRule.verdict(verdictRule, result.statusCode(), location,
                answeredBody);
        String matchedRow = KeepAliveVerdictRule.matchedRowLabel(verdictRule, result.statusCode(),
                location, answeredBody);
        if (!matchedRow.isEmpty()) {
            trail.step(token, ref, text("probe.verdict.ruleHit", matchedRow),
                    text("probe.verdict.ruleHitDetail", verdict.human()));
        }
        String note = switch (verdict) {
            case VALID -> text("probe.verdict.validNote");
            case EXPIRED -> text("probe.verdict.expiredNote");
            case UNKNOWN -> text("probe.verdict.unknownNote",
                    String.valueOf(result.statusCode()),
                    location == null ? "" : text("probe.verdict.location", location));
            case FAILED -> "";
        };
        trail.step(token, ref, text("probe.verdict.title", verdict.human()), note);
        if (verdict == Verdict.VALID) {
            // Fresh evidence also heals a row parked invalid by an earlier verdict (same
            // self-heal the enable pre-check performs), so the light and the five
            // consumption gates follow the newest proof instead of a stale conclusion.
            jdbc.update("UPDATE tp_login_state SET last_verified_at = now(),"
                            + " status = 1, last_keepalive_verdict = 'VALID', updated_at = now() WHERE id = :id",
                    new MapSqlParameterSource("id", id));
        }
        if (verdict == Verdict.EXPIRED) {
            // Expiry evidence is handled as expiry, not only displayed: the row is
            // marked invalid through the shared verified door (every consumption gate
            // follows) and a running keep-alive parks itself with the cause, so no
            // scheduler keeps polling a dead session.
            loginStateService.markVerified(id, false);
            String reason = text("probe.verdict.expiredAction",
                    matchedRow.isEmpty() ? verdict.human() : matchedRow);
            jdbc.update("UPDATE tp_login_state SET"
                            + " last_keepalive_verdict = 'EXPIRED',"
                            + " keepalive_enabled = CASE WHEN keepalive_enabled = 1 THEN 0 ELSE keepalive_enabled END,"
                            + " keepalive_stop_reason = CASE WHEN keepalive_enabled = 1 THEN :reason ELSE keepalive_stop_reason END,"
                            + " keepalive_fail_streak = 0, updated_at = now() WHERE id = :id",
                    new MapSqlParameterSource("id", id).addValue("reason", reason));
            trail.step(token, ref, text("probe.verdict.expiredHandled"), reason);
        }
        return closed(token, ref, verdict);
    }

    private ProbeResult fail(String token, String ref, String summary, String detail) {
        trail.error(token, ref, summary, detail);
        return closed(token, ref, Verdict.FAILED);
    }

    private ProbeResult closed(String token, String ref, Verdict verdict) {
        trail.step(token, ref, text("probe.end.title", verdict.human()), null);
        return new ProbeResult(token, verdict, verdict.human());
    }

    /**
     * Effective verdict rule for this trial: the document the operator is editing
     * wins, then the row's stored rule, then the hot shipped preset. A stored
     * document that is still one of the shipped presets follows the CURRENT preset,
     * so a preset upgrade reaches rows the enable door stamped earlier.
     */
    private String effectiveRuleDocument(LoginStateInfo info, String expiryRule) {
        String fallback = governanceKeys.keepaliveDefaultExpiryRule();
        String authored = expiryRule == null || expiryRule.isBlank()
                ? info.keepaliveExpiryRule() : expiryRule;
        if (authored == null || authored.isBlank()) {
            return fallback;
        }
        try {
            return KeepAliveVerdictRule.looksLikeShippedPreset(KeepAliveVerdictRule.parse(authored))
                    ? fallback : authored;
        } catch (RuntimeException unreadable) {
            // Keep the document as-is: the parse at the call site refuses it with the
            // offending row named.
            return authored;
        }
    }

    /** Resolves one probe sentence from the probe bundle. */
    private static String text(String key, Object... args) {
        return LocaleBundleText.text(BUNDLE, key, args);
    }

    private static String firstHttpOrigin(List<String> origins) {
        if (origins == null) {
            return null;
        }
        for (String origin : origins) {
            String url = ProbeExchangeRunner.normalizedHttpUrl(origin);
            if (url != null) {
                return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            }
        }
        return null;
    }

    /**
     * Legacy bucket-snapshot parser (compatibility read point only — new
     * writes never touch the bucket column). Turns a snapshot object into
     * real request headers. The trail echo itself comes from the runner's
     * single-source request rendering, so this door no longer keeps its own
     * masked-string copy. Handles all three ledger kinds; throws when the
     * snapshot yields nothing replayable.
     */
    private void buildAuthHeaders(String kind, byte[] rawState, Map<String, String> headers) {
        String content = new String(rawState, StandardCharsets.UTF_8).strip();
        if (content.isEmpty()) {
            throw new ServiceException(text("probe.error.emptySnapshot"), BizErrorCode.VALIDATION_ERROR);
        }
        if ("token".equals(kind)) {
            String token = content.startsWith("{") ? jsonText(content, "token") : content;
            headers.put("Authorization", "Bearer " + token);
            return;
        }
        StringBuilder real = new StringBuilder();
        for (String[] pair : cookiePairs(content, kind)) {
            if (real.length() > 0) {
                real.append("; ");
            }
            real.append(pair[0]).append('=').append(pair[1]);
        }
        headers.put("Cookie", real.toString());
    }

    /** Cookie name/value pairs from either Playwright snapshot or cookie lists. */
    private List<String[]> cookiePairs(String content, String kind) {
        List<String[]> pairs = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(content);
            JsonNode cookies = root.isArray() ? root : root.path("cookies");
            for (JsonNode cookie : cookies) {
                String name = cookie.path("name").asText("");
                String value = cookie.path("value").asText("");
                if (!name.isEmpty() && !value.isEmpty()) {
                    pairs.add(new String[]{name, value});
                }
            }
        } catch (Exception unparsable) {
            if ("cookie_set".equals(kind)) {
                // legacy raw form: "k1=v1; k2=v2"
                for (String piece : content.split(";")) {
                    String[] pair = piece.strip().split("=", 2);
                    if (pair.length == 2 && !pair[0].isEmpty() && !pair[1].isEmpty()) {
                        pairs.add(new String[]{pair[0], pair[1]});
                    }
                }
            }
        }
        if (pairs.isEmpty()) {
            throw new ServiceException(text("probe.error.noCookie", kind), BizErrorCode.VALIDATION_ERROR);
        }
        return pairs;
    }

    private String jsonText(String content, String field) {
        try {
            String value = objectMapper.readTree(content).path(field).asText("");
            if (value.isEmpty()) {
                throw new ServiceException(text("probe.error.missingField", field, field),
                        BizErrorCode.VALIDATION_ERROR);
            }
            return value;
        } catch (ServiceException explicit) {
            throw explicit;
        } catch (Exception malformed) {
            throw new ServiceException(text("probe.error.notJson"), BizErrorCode.VALIDATION_ERROR);
        }
    }

    private int timeoutMs() {
        try {
            return Math.max(1000, Integer.parseInt(
                    configService.getValue(TIMEOUT_KEY, String.valueOf(TIMEOUT_DEFAULT_MS)).strip()));
        } catch (NumberFormatException drift) {
            return TIMEOUT_DEFAULT_MS;
        }
    }
}
