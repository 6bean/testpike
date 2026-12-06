package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.LocaleBundleText;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import com.sixbean.testpike.core.webelement.api.dto.WebElementAnchorInput;
import com.sixbean.testpike.core.webelement.api.dto.WebElementLocateRunView;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.sixbean.testpike.common.util.ExploreEnvelopeContract;

/**
 * Door behind the element editor "test locate" action: hands one element's
 * anchors to the executor in the ledger order, and opens the run's own process
 * tail so the operator can watch every anchor attempt instead of waiting for
 * one opaque verdict.
 *
 * <p>Three things stay single-sourced here:
 * <ul>
 *   <li>the anchor order — rows go out exactly as the ledger stores them (the
 *       operator's arrangement); the executor never re-scores, so there is no
 *       second ordering source;</li>
 *   <li>the per-request cap — read fresh from {@link #MAX_ANCHORS_KEY} on every
 *       call and clamped into the seeded range;</li>
 *   <li>the element identity — read from the ledger row, never claimed by the
 *       caller, so a locate run can never point at another project's element.</li>
 * </ul>
 *
 * <p>The dispatch returns as soon as the task is filed; per-anchor outcomes
 * land later as frames of the same tail (see the result write-back hook), which
 * keeps an HTTP request from riding on a page load.
 */
@Component
public class WebElementAnchorLocateProbe {

    /** Ledger job kind of a locate run: its own tail, never the survey stream. */
    public static final String JOB_KIND = "web-element-locate";

    /** Hot key: how many anchors one locate run may try. */
    public static final String MAX_ANCHORS_KEY = "element.locate.max-anchors";
    static final int MAX_ANCHORS_DEFAULT = 50;
    static final int MAX_ANCHORS_MIN = 1;
    static final int MAX_ANCHORS_MAX = 200;

    /** Envelope action the executor dispatches on. */
    public static final String ACTION = "locate-anchors";

    /** Envelope fields the result-side write-back reads back from the task row. */
    public static final String RUN_TOKEN_FIELD = "locateRunToken";
    public static final String ELEMENT_ID_FIELD = "locateElementId";

    private static final String BUNDLE = "locales.web-element-locate";

    private final WebElementService webElementService;
    private final ExecTaskService execTaskService;
    private final TaskEventWriter events;
    private final ConfigService configService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WebElementAnchorLocateProbe(WebElementService webElementService,
                                       ExecTaskService execTaskService,
                                       TaskEventWriter events,
                                       ConfigService configService) {
        this.webElementService = webElementService;
        this.execTaskService = execTaskService;
        this.events = events;
        this.configService = configService;
    }

    /**
     * Starts one locate run for a ledger element.
     *
     * @param elementId element whose anchors are tried (the ledger row owns the
     *                  project and the stored anchor set)
     * @param body      call payload: {@code pageUrl} required, {@code anchors}
     *                  optional (unsaved editor rows), {@code loginStateName}
     *                  optional
     * @return the filed run: task id, tail token and the anchor counts
     */
    public WebElementLocateRunView start(long elementId, Map<String, Object> body) {
        WebElementView element = webElementService.findById(elementId);
        Long projectId = element.projectId();
        if (projectId == null || projectId <= 0) {
            throw refusal("locate.refusal.project", "webelement.locate.project_missing", elementId);
        }
        String pageUrl = readText(body, "pageUrl");
        if (!(pageUrl.startsWith("http://") || pageUrl.startsWith("https://"))) {
            throw refusal("locate.refusal.url", "webelement.locate.url_invalid", pageUrl);
        }
        List<WebElementAnchorInput> declared = anchorsOf(body, element);
        if (declared.isEmpty()) {
            throw refusal("locate.refusal.anchors", "webelement.locate.anchors_missing", elementId);
        }
        int cap = maxAnchors();
        List<WebElementAnchorInput> tried = declared.size() > cap ? declared.subList(0, cap) : declared;
        int dropped = declared.size() - tried.size();
        String loginStateName = readText(body, "loginStateName");

        String token = events.newRunToken();
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("kind", ExploreEnvelopeContract.EXPLORE_ACT_KIND);
        envelope.put("target", "web");
        envelope.put("action", ACTION);
        envelope.put("url", pageUrl);
        ArrayNode rows = envelope.putArray("anchors");
        for (WebElementAnchorInput anchor : tried) {
            ObjectNode row = rows.addObject();
            row.put("type", anchor.type());
            row.put("value", anchor.value());
            if (anchor.strength() != null) {
                row.put("strength", anchor.strength());
            }
            if (anchor.note() != null && !anchor.note().isBlank()) {
                row.put("note", anchor.note());
            }
        }
        envelope.putObject("arguments").put("maxAnchors", cap);
        if (!loginStateName.isEmpty()) {
            envelope.putObject("sessionState").put("name", loginStateName);
        }
        envelope.put(RUN_TOKEN_FIELD, token);
        envelope.put(ELEMENT_ID_FIELD, element.id());

        long taskId = execTaskService.createExploreAct(projectId, serialize(envelope));
        String ref = String.valueOf(element.id());
        events.step(JOB_KIND, ref, token,
                LocaleBundleText.text(BUNDLE, "locate.begin.title", tried.size(), pageUrl),
                LocaleBundleText.text(BUNDLE, "locate.begin.detail", declared.size(), tried.size(),
                        cap, dropped));
        return new WebElementLocateRunView(projectId, element.id(), taskId, token, pageUrl,
                tried.size(), dropped);
    }

    /**
     * Anchors to try: unsaved rows from the request when present (the editor
     * may hand over edits not yet saved), otherwise the stored ledger set.
     * Either way the order is the caller's/ledger's order, untouched.
     */
    private List<WebElementAnchorInput> anchorsOf(Map<String, Object> body, WebElementView element) {
        Object raw = body == null ? null : body.get("anchors");
        if (!(raw instanceof List<?> list)) {
            return element.anchors() == null ? List.of() : element.anchors();
        }
        List<WebElementAnchorInput> rows = new ArrayList<>();
        for (int index = 0; index < list.size(); index++) {
            if (!(list.get(index) instanceof Map<?, ?> row)) {
                continue;
            }
            String type = readText(row, "type");
            String value = readText(row, "value");
            if (type.isEmpty() || value.isEmpty()) {
                throw refusal("locate.refusal.anchor.row", "webelement.locate.anchor_incomplete",
                        index + 1);
            }
            Double strength = row.get("strength") instanceof Number number
                    ? number.doubleValue() : null;
            String note = readText(row, "note");
            rows.add(new WebElementAnchorInput(type, value, strength, note.isEmpty() ? null : note));
        }
        return rows;
    }

    /** Effective per-request cap: fresh read, clamped, unreadable falls back. */
    int maxAnchors() {
        String raw = configService.getValue(MAX_ANCHORS_KEY, String.valueOf(MAX_ANCHORS_DEFAULT));
        int value;
        try {
            value = Integer.parseInt(raw == null ? "" : raw.strip());
        } catch (NumberFormatException notANumber) {
            return MAX_ANCHORS_DEFAULT;
        }
        if (value < MAX_ANCHORS_MIN) {
            return MAX_ANCHORS_MIN;
        }
        return Math.min(value, MAX_ANCHORS_MAX);
    }

    /** Refusal carrying the message key and its display values (three-part fix text). */
    private ServiceException refusal(String key, String messageKey, Object... values) {
        return new ServiceException(LocaleBundleText.text(BUNDLE, key, values),
                BizErrorCode.VALIDATION_ERROR).withMessageKey(messageKey, values);
    }

    private String serialize(ObjectNode envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException impossible) {
            throw new ServiceException(LocaleBundleText.text(BUNDLE, "locate.refusal.anchors", 0L),
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("webelement.locate.serialize_failed");
        }
    }

    private static String readText(Map<?, ?> source, String key) {
        Object raw = source == null ? null : source.get(key);
        return raw == null ? "" : String.valueOf(raw).strip();
    }
}
