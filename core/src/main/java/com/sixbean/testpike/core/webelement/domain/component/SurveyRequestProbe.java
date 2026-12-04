package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.events.domain.component.ProbeRequestMethods;
import com.sixbean.testpike.core.events.domain.component.ProbeTrailRecorder;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One real request probe for a page survey: sends the declared method, headers
 * and body once so the operator sees whether the target answers before the DOM
 * collection starts. Every step rides the shared process-event ledger under the
 * explore tail (same job kind and anchor the survey run already writes), so the
 * probe and the collection show up in one window instead of a second channel.
 *
 * <p>The outbound exchange, the request/response rendering and the secret
 * masking come from {@link ProbeExchangeRunner} - the same single source the
 * login-state and credential test doors use. Nothing here re-implements
 * transport or masking.
 *
 * <p>The probe never blocks the collection: a transport failure, a timeout, a
 * 4xx or a 5xx answer is classified and recorded, and the caller continues with
 * the page collection exactly as a plain GET survey would.
 */
@Component
public class SurveyRequestProbe {

    /** Ledger job kind shared with the survey run tail (single window). */
    public static final String JOB_KIND = "explore";

    /** Hot knob for the per-request wait budget. */
    public static final String TIMEOUT_KEY = "element.survey.probe-timeout-ms";
    public static final int TIMEOUT_DEFAULT_MS = 10000;

    private static final String BUNDLE = "locales.survey-probe";

    /** Answer family the caller branches on (collection never stops on a probe). */
    public enum AnswerFamily {
        /** 2xx: the target accepted the request. */
        ACCEPTED,
        /** 4xx: the target refused this request shape. */
        REFUSED,
        /** 5xx: the target itself failed the request. */
        SERVER_ERROR,
        /** No answer inside the wait budget. */
        TIMEOUT,
        /** The request never reached the target. */
        UNREACHABLE
    }

    /** One probe outcome: family, raw status (0 when no answer), elapsed, display line. */
    public record ProbeOutcome(AnswerFamily family, int statusCode, long elapsedMillis,
                               String summary) {

        public boolean accepted() {
            return family == AnswerFamily.ACCEPTED;
        }
    }

    private final TaskEventWriter events;
    private final ProbeExchangeRunner runner;
    private final ProbeTrailRecorder trail;
    private final ConfigService configService;

    public SurveyRequestProbe(TaskEventWriter events, ProbeExchangeRunner runner,
                              ConfigService configService) {
        this.events = events;
        this.runner = runner;
        this.configService = configService;
        this.trail = new ProbeTrailRecorder(events, JOB_KIND, runner);
    }

    /**
     * Sends one probe request and records the whole exchange on the explore tail.
     *
     * @param sessionId explore session whose tail receives the frames
     * @param method    declared method; blank falls back to GET
     * @param url       target address (already validated by the survey envelope)
     * @param headers   declared request headers (secret values are masked in the tail)
     * @param body      declared request body, null for no body
     * @return the classified outcome; never null
     */
    public ProbeOutcome probe(long sessionId, String method, String url,
                              Map<String, String> headers, String body) {
        return probeWith(trail, String.valueOf(sessionId), null, method, url, headers, body);
    }

    /**
     * Same exchange on another ledger face: the pre-dispatch test door keys its
     * frames under its own job kind and business anchor, so a trial run never
     * mixes into a survey session's collection window. The frame sequence,
     * masking and transport stay here — the single source both doors share.
     * A supplied run token joins several exchanges into one window (multi-verb
     * tests); a blank one starts a fresh run.
     */
    public ProbeOutcome probeOn(String jobKind, String jobRef, String runToken, String method,
                                String url, Map<String, String> headers, String body) {
        ProbeTrailRecorder recorder = new ProbeTrailRecorder(events, jobKind, runner);
        return probeWith(recorder, jobRef == null ? "" : jobRef, runToken, method, url, headers, body);
    }

    private ProbeOutcome probeWith(ProbeTrailRecorder trail, String ref, String runToken,
                                   String method, String url, Map<String, String> headers,
                                   String body) {
        String verb = ProbeRequestMethods.normalize(method, "GET");
        int timeoutMs = timeoutMs();
        Map<String, String> effective = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((name, value) -> {
                if (name != null && !name.isBlank()) {
                    effective.put(name.strip(), value == null ? "" : value);
                }
            });
        }
        if (!SurveyRequestEnvelope.supportsMethod(verb)) {
            String summary = text("probe.refusal.method", verb,
                    SurveyRequestEnvelope.methodLabels());
            trail.error(trail.newRunToken(), ref, summary, url);
            return new ProbeOutcome(AnswerFamily.REFUSED, 0, 0L, summary);
        }
        if (body != null && !body.isBlank()
                && effective.keySet().stream().noneMatch("content-type"::equalsIgnoreCase)) {
            // Body-carrying rounds default their media type to JSON; an
            // explicitly declared header of the same name always wins.
            effective.put("Content-Type", "application/json");
        }
        String token = runToken == null || runToken.isBlank() ? trail.newRunToken() : runToken;
        String bodyText = body == null ? "" : body;
        trail.step(token, ref, text("probe.begin.title", verb, url),
                text("probe.begin.detail", effective.size(),
                        bodyText.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                        timeoutMs));
        ProbeExchangeRunner.TrailPiece requestTrail =
                runner.renderRequestTrail(verb, url, effective);
        trail.step(token, ref, text("probe.request.title", verb, url),
                requestTrail.text() + bodyPreview(bodyText),
                requestTrail.sealed(), requestTrail.full());
        ProbeExchangeRunner.ExchangeResult result;
        try {
            result = runner.run(verb, url, effective, bodyText.isEmpty() ? null : bodyText,
                    timeoutMs);
        } catch (IOException transport) {
            boolean timedOut = transport instanceof HttpTimeoutException;
            trail.transportError(token, ref, url, transport, timeoutMs);
            AnswerFamily family = timedOut ? AnswerFamily.TIMEOUT : AnswerFamily.UNREACHABLE;
            String summary = timedOut
                    ? text("probe.outcome.timeout", timeoutMs)
                    : text("probe.outcome.transport", String.valueOf(transport.getMessage()));
            trail.error(token, ref, summary, outcomeDetail(verb, url, family));
            return new ProbeOutcome(family, 0, 0L, summary);
        }
        AnswerFamily family = familyOf(result.statusCode());
        String summary = summaryOf(family, result.statusCode());
        trail.responseStepAndVerdict(token, ref, result);
        trail.step(token, ref, summary, outcomeDetail(verb, url, family));
        return new ProbeOutcome(family, result.statusCode(), result.elapsedMillis(), summary);
    }

    /** Wait budget (hot knob; an unreadable row falls back to the factory value). */
    private int timeoutMs() {
        try {
            int value = Integer.parseInt(configService
                    .getValue(TIMEOUT_KEY, String.valueOf(TIMEOUT_DEFAULT_MS)).strip());
            return value > 0 ? value : TIMEOUT_DEFAULT_MS;
        } catch (RuntimeException drift) {
            return TIMEOUT_DEFAULT_MS;
        }
    }

    static AnswerFamily familyOf(int statusCode) {
        if (statusCode >= 200 && statusCode < 300) {
            return AnswerFamily.ACCEPTED;
        }
        if (statusCode >= 500) {
            return AnswerFamily.SERVER_ERROR;
        }
        return AnswerFamily.REFUSED;
    }

    private String summaryOf(AnswerFamily family, int statusCode) {
        return switch (family) {
            case ACCEPTED -> text("probe.outcome.accepted", statusCode);
            case SERVER_ERROR -> text("probe.outcome.server", statusCode);
            default -> text("probe.outcome.refused", statusCode);
        };
    }

    /** Body preview for the request frame: length only, the payload itself is not echoed. */
    private String bodyPreview(String body) {
        return body.isEmpty() ? "" : "\n" + text("probe.request.body",
                body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }

    private String outcomeDetail(String verb, String url, AnswerFamily family) {
        return text("probe.outcome.detail", verb, url, familyLine(family));
    }

    private static String familyLine(AnswerFamily family) {
        return switch (family) {
            case ACCEPTED -> "2xx";
            case REFUSED -> "4xx";
            case SERVER_ERROR -> "5xx";
            case TIMEOUT -> "timeout";
            case UNREACHABLE -> "unreachable";
        };
    }

    private static String text(String key, Object... args) {
        return LocaleBundleText.text(BUNDLE, key, args);
    }
}
