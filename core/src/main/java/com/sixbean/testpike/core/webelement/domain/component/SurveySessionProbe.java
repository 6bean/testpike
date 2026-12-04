package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.executor.domain.component.ProductionDispatchDoor;
import com.sixbean.testpike.core.session.api.dto.SessionAuthHeader;
import com.sixbean.testpike.core.session.domain.component.SessionStateSupport;
import com.sixbean.testpike.core.webelement.api.dto.SurveyProbeView;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Door that answers "would this declared request reach the page?" for one
 * survey session, reading the request picture the session row froze at
 * dispatch time (method, masked envelope, login-state handle).
 *
 * <p>Three sources meet here exactly once:
 * <ul>
 *   <li>the session row — the method, the stored envelope and the start url;</li>
 *   <li>{@link SessionStateSupport#probeAuthHeader} — the real credential
 *       header of a bound login state (the only channel that carries a secret
 *       value; stored header values stay masked);</li>
 *   <li>{@link SurveyRequestProbe} — the one real exchange plus its process
 *       frames, shared with the try-it door.</li>
 * </ul>
 *
 * <p>Production writes keep their two locks: the family master key is re-read
 * on every probe (turning it off takes effect immediately) and only sessions
 * created through the survey door — which already carried the per-request
 * confirmation — reach this path at all.
 *
 * <p>The probe never blocks the collection; the caller decides what to do with
 * the answer family.
 */
@Component
public class SurveySessionProbe {

    /** Header value placeholder written when a secret was masked at storage. */
    private static final String MASK = SurveyRequestEnvelope.MASK;

    private static final String BUNDLE = "locales.survey-probe";

    /** Answer codes that mean "this credential is no longer accepted". */
    private static final java.util.Set<Integer> AUTH_REFUSALS = SurveyProbeGuidance.AUTH_REFUSALS;

    private final ExploreService exploreService;
    private final SurveyRequestProbe probe;
    private final SessionStateSupport sessionStateSupport;
    private final ProductionDispatchDoor productionDispatchDoor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public SurveySessionProbe(ExploreService exploreService, SurveyRequestProbe probe,
                              SessionStateSupport sessionStateSupport,
                              ProductionDispatchDoor productionDispatchDoor) {
        this.exploreService = exploreService;
        this.probe = probe;
        this.sessionStateSupport = sessionStateSupport;
        this.productionDispatchDoor = productionDispatchDoor;
    }

    /**
     * Sends the declared request of one survey session once and reports the
     * outcome family.
     *
     * @param sessionId survey session whose request picture is replayed
     * @return outcome carrying the family, status, elapsed time and the
     *         display line; never null
     */
    public SurveyProbeView probeSession(long sessionId) {
        ExploreSessionView session = exploreService.get(sessionId);
        if (!WebElementSurveyCollector.isSurveyGoal(session.getGoalText())) {
            throw new ServiceException("会话 #" + sessionId
                    + " 不是页面测绘会话，没有可试打的请求记录——请到「页面元素库」页点「测绘此页」发起测绘后，"
                    + "再在测绘弹窗里点「测试」。", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.probe.not_survey_session", sessionId);
        }
        JsonNode envelope = readEnvelope(session.getRequestEnvelope());
        String method = firstNonBlank(verbOf(envelope), session.getRequestMethod());
        String url = session.getStartUrl() == null ? "" : session.getStartUrl().strip();
        productionDispatchDoor.refuseUnconfirmedProductionWrite(method, url, true,
                WebElementSurveyDispatch.ALLOW_PROD_WRITE_KEY,
                WebElementSurveyDispatch.PRODUCTION_WORDINGS);

        Map<String, String> headers = new LinkedHashMap<>();
        int maskedEntries = collectHeaders(envelope, headers);
        boolean authApplied = applyLoginStateHeader(session, headers);
        String body = bodyOf(envelope);
        SurveyRequestProbe.ProbeOutcome outcome = probe.probe(sessionId, method, url, headers, body);
        boolean authRetried = false;
        if (authApplied && AUTH_REFUSALS.contains(outcome.statusCode())) {
            // An expired credential is the most common cause of a 401/403 on a
            // bound login state; re-read it once (the ledger is the source of
            // truth) and retry exactly once before the verdict stands.
            applyLoginStateHeader(session, headers);
            outcome = probe.probe(sessionId, method, url, headers, body);
            authRetried = true;
        }
        String verb = method.toUpperCase(Locale.ROOT);
        String guidanceKey = SurveyProbeGuidance.key(outcome, authApplied);
        String guidance = SurveyProbeGuidance.sentence(outcome, authApplied, verb, url);
        return new SurveyProbeView(session.getProjectId(), sessionId, verb, url,
                outcome.family().name(), outcome.statusCode(), outcome.elapsedMillis(),
                outcome.summary(), authApplied, maskedEntries, guidanceKey, guidance, authRetried);
    }

    /** Short label of the page that carries the fix for one answer family. */
    public static String fixPath(boolean authApplied) {
        return SurveyProbeGuidance.fixPath(authApplied);
    }

    /** Stored envelope text, or an empty object when the row carries none. */
    private JsonNode readEnvelope(String envelopeJson) {
        if (envelopeJson == null || envelopeJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(envelopeJson);
            return node == null || node.isMissingNode() ? objectMapper.createObjectNode() : node;
        } catch (Exception malformed) {
            // An unreadable envelope is the legacy plain-GET survey row.
            return objectMapper.createObjectNode();
        }
    }

    private static String verbOf(JsonNode envelope) {
        String method = envelope.path("method").asText("");
        return method.isBlank() ? null : method;
    }

    /**
     * Copies the stored header table, dropping entries whose value was masked
     * at storage: a masked value is not resent (the login-state channel is the
     * only secret carrier), and the count of dropped entries is reported so the
     * operator sees why the request differs from the form.
     */
    private int collectHeaders(JsonNode envelope, Map<String, String> target) {
        JsonNode stored = envelope.path("headers");
        if (!stored.isObject()) {
            return 0;
        }
        int masked = 0;
        var fields = stored.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            String name = entry.getKey() == null ? "" : entry.getKey().strip();
            if (name.isEmpty()) {
                continue;
            }
            String value = entry.getValue().asText("");
            if (MASK.equals(value)) {
                masked++;
                continue;
            }
            target.put(name, value);
        }
        return masked;
    }

    /**
     * Adds the real credential header of the bound login state. The header
     * value never leaves this method; a state that cannot produce a header
     * (snapshot form) refuses with the remedy naming the ledger page.
     */
    private boolean applyLoginStateHeader(ExploreSessionView session, Map<String, String> headers) {
        String stateName = session.getLoginStateName();
        if (stateName == null || stateName.isBlank() || session.getProjectId() == null) {
            return false;
        }
        SessionAuthHeader header = sessionStateSupport.probeAuthHeader(
                session.getProjectId(), stateName);
        headers.put(header.name(), header.value());
        return true;
    }

    /** Stored body: a JSON document verbatim, or the form fields re-encoded. */
    private String bodyOf(JsonNode envelope) {
        JsonNode json = envelope.path("body");
        if (json.isObject() || json.isArray()) {
            return json.toString();
        }
        JsonNode form = envelope.path("form");
        if (!form.isObject()) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        var names = form.fields();
        while (names.hasNext()) {
            var entry = names.next();
            fields.put(entry.getKey(), entry.getValue().asText(""));
        }
        return SurveyRequestSnapshot.encodeForm(fields);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) {
            return preferred.strip();
        }
        return fallback == null || fallback.isBlank() ? SurveyRequestEnvelope.METHOD_GET
                : fallback.strip();
    }
}
