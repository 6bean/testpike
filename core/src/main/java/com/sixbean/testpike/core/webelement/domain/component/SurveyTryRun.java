package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.config.LocaleThreadScope;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.api.dto.TaskEventRunRow;
import com.sixbean.testpike.core.events.domain.component.ProbeExchangeRunner;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.domain.component.ProductionDispatchDoor;
import com.sixbean.testpike.core.session.api.dto.SessionAuthHeader;
import com.sixbean.testpike.core.session.domain.component.SessionStateSupport;
import com.sixbean.testpike.core.webelement.api.dto.SurveyTryView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pre-dispatch test door of the page survey: sends the request the operator is
 * editing (method, headers, body, login state) before any collection starts,
 * and streams every step of that exchange into its own process window.
 *
 * <p>Why it exists: a survey session can only try the request it already froze,
 * which means a wrong address or header costs a full dispatch first. This door
 * lets the operator debug the request inside the survey dialog and only then
 * commit to a collection. Nothing is collected and no ledger row is written.
 *
 * <p>Posture:
 * <ul>
 *   <li>one ledger face per project — {@code jobRef} is derived from the
 *       project id, every test run gets its own run token, so the dialog can
 *       list recent tests and replay any of them (R67 revisit entry);</li>
 *   <li>frames ride the shared {@link TaskEventWriter}; the exchange itself is
 *       the same {@link SurveyRequestProbe} the try-it door uses, so masking,
 *       budgets and verdict wording cannot drift;</li>
 *   <li>the exchange runs on a virtual thread and the door answers the run
 *       token immediately: the console follows real frames instead of waiting
 *       out the request inside one HTTP round trip (R62);</li>
 *   <li>several ticked verbs run one after another inside the same run, so the
 *       window reads as one test session;</li>
 *   <li>a terminal frame always lands, success or failure, so the tail window
 *       settles instead of following forever.</li>
 * </ul>
 */
@Component
public class SurveyTryRun {

    private static final Logger log = LoggerFactory.getLogger(SurveyTryRun.class);

    /** Ledger job kind of the pre-dispatch test face (own window, no bleed). */
    public static final String JOB_KIND = "web-element-survey-try";

    /** Business anchor prefix; the project id completes it. */
    static final String ANCHOR_PREFIX = "survey-try-";

    private static final String BUNDLE = "locales.survey-probe";

    private final SurveyRequestProbe probe;
    private final SessionStateSupport sessionStateSupport;
    private final ProductionDispatchDoor productionDispatchDoor;
    private final TaskEventWriter events;
    private final TaskEventWindowReader windowReader;

    public SurveyTryRun(SurveyRequestProbe probe, SessionStateSupport sessionStateSupport,
                        ProductionDispatchDoor productionDispatchDoor,
                        TaskEventWriter events, TaskEventWindowReader windowReader) {
        this.probe = probe;
        this.sessionStateSupport = sessionStateSupport;
        this.productionDispatchDoor = productionDispatchDoor;
        this.events = events;
        this.windowReader = windowReader;
    }

    /** Business anchor of one project's test face. */
    public static String anchorOf(long projectId) {
        return ANCHOR_PREFIX + projectId;
    }

    /**
     * Starts one test run and returns its run token at once.
     *
     * <p>Everything judged before the first frame is synchronous: address
     * shape, the production-write lock and the login-state header. A refusal
     * therefore creates no event row and no background thread.
     *
     * @param snapshots one envelope per ticked verb, in menu order
     */
    public SurveyTryView start(long projectId, String startUrl,
                               SurveyRequestSnapshot snapshot, boolean confirmProductionWrite) {
        String url = ProbeExchangeRunner.normalizedHttpUrl(startUrl);
        if (url == null) {
            throw new ServiceException(text("probe.try.refuse.url", startUrl),
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.try.url_missing", startUrl);
        }
        if (snapshot == null) {
            throw new ServiceException(text("probe.try.refuse.methods"),
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("webelement.survey.method_required");
        }
        productionDispatchDoor.refuseUnconfirmedProductionWrite(snapshot.method(), url,
                confirmProductionWrite, WebElementSurveyDispatch.ALLOW_PROD_WRITE_KEY,
                WebElementSurveyDispatch.PRODUCTION_WORDINGS);

        Map<String, String> headers = new LinkedHashMap<>();
        snapshot.headers().forEach((name, value) -> {
            if (name != null && !name.isBlank()) {
                headers.put(name.strip(), value == null ? "" : value);
            }
        });
        boolean authApplied = false;
        if (snapshot.loginStateBound()) {
            SessionAuthHeader header = sessionStateSupport.probeAuthHeader(projectId,
                    snapshot.loginStateName());
            headers.put(header.name(), header.value());
            authApplied = true;
        }
        String body = snapshot.bodyText();
        String method = snapshot.method();
        String anchor = anchorOf(projectId);
        String runToken = UUID.randomUUID().toString().replace("-", "");
        boolean finalAuthApplied = authApplied;
        Thread.ofVirtual().name("survey-try-" + runToken).start(
                LocaleThreadScope.wrapCurrentLocale(() -> exchange(anchor, runToken,
                        method, url, headers, body, finalAuthApplied)));
        return new SurveyTryView(runToken, projectId, method, url);
    }

    /** One exchange plus its terminal frame, off the request thread. */
    void exchange(String anchor, String runToken, String method, String url,
                  Map<String, String> headers, String body, boolean authApplied) {
        try {
            SurveyRequestProbe.ProbeOutcome outcome = probe.probeOn(JOB_KIND, anchor,
                    runToken, method, url, headers, body);
            String summary = text("probe.try.terminal", outcome.summary());
            String guidance = SurveyProbeGuidance.sentence(outcome, authApplied, method, url);
            events.terminal(JOB_KIND, anchor, runToken, summary, guidance);
        } catch (RuntimeException died) {
            // A door failure still has to close the window honestly: log the
            // cause and leave an error plus a terminal frame behind.
            log.warn("Survey test exchange aborted: runToken={} reason={}", runToken,
                    died.getMessage());
            String summary = text("probe.try.aborted", String.valueOf(died.getMessage()));
            events.error(JOB_KIND, anchor, runToken, summary, url);
            events.terminal(JOB_KIND, anchor, runToken, summary, null);
        }
    }

    /** Cursor window of one test run (unknown tokens honestly answer empty). */
    public List<TaskEventRow> events(long projectId, String runToken, long cursor, Integer limit) {
        return windowReader.since(JOB_KIND, anchorOf(projectId), runToken, cursor, limit);
    }

    /** Recent test runs of one project, newest first (revisit list). */
    public List<TaskEventRunRow> runs(long projectId, Integer limit) {
        return windowReader.runs(JOB_KIND, anchorOf(projectId), limit);
    }

    private static String text(String key, Object... args) {
        return LocaleBundleText.text(BUNDLE, key, args);
    }
}
