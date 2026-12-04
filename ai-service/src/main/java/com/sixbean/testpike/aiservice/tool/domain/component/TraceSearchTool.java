package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.trace.infrastructure.remote.TraceSearchHitView;
import com.sixbean.testpike.aiservice.trace.infrastructure.remote.TraceSearchReply;
import com.sixbean.testpike.common.exception.ServiceException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Read-only process trace search built-in: the model asks "what did the
 * system actually do for this case / in this conversation", and the core door
 * answers with bounded previews plus a page anchor per hit.
 * <p>Scope is server-carried: {@code projectId} and the current account are
 * taken from the run context, never from the tool arguments, so a prompt can
 * not widen the visible segment. Execution snapshots are sliced by project;
 * dialog frames by project AND session owner — a cross-account frame is
 * invisible rather than refused, and the core note states that honestly.
 * <p>Every hit is a preview only (the core caps the body) and the whole block
 * passes through {@link ToolResultBudgetFolder} once — the same single
 * folding source the dispatcher route uses, never a second truncator. A door
 * outage degrades to a readable refusal with the reason and the next step
 * (fail-soft, same posture as the retrieval tool).
 */
@Component
public class TraceSearchTool {

    /** FC tool name. */
    public static final String NAME = "trace.search";

    private static final Logger log = LoggerFactory.getLogger(TraceSearchTool.class);

    /** Look-back default and ceiling mirror the core door (days). */
    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 30;

    private static final String PARAMETERS_JSON = """
            {"type":"object","properties":{
              "keyword":{"type":"string",
                "description":"Free text to look for in the recorded step or frame body"},
              "source":{"type":"string","enum":["exec","chat","all"],
                "description":"Where to search: execution step snapshots, dialog frames, or both"},
              "caseId":{"type":"integer",
                "description":"Restrict execution snapshots to one test case"},
              "days":{"type":"integer","minimum":1,"maximum":30,
                "description":"Look-back window in days, 7 by default"},
              "limit":{"type":"integer","minimum":1,
                "description":"Maximum number of rows to return"}},
            "required":["keyword"]}""";

    private static final String DESCRIPTION =
            "Search the recorded process of this project (execution step snapshots and "
                    + "dialog frames) and get short previews with a page anchor per hit. "
                    + "Use it when the user asks what happened in an earlier run or "
                    + "conversation; the preview is truncated, so open the anchor for the "
                    + "full record. The visible scope is fixed by the platform — you can "
                    + "not pass a project or account.";

    private final CoreGateway coreGateway;
    private final ObjectMapper mapper;
    private final ToolResultBudgetFolder budgetFolder;

    public TraceSearchTool(CoreGateway coreGateway, ObjectMapper mapper,
                           Optional<ToolResultBudgetFolder> budgetFolder) {
        this.coreGateway = coreGateway;
        this.mapper = mapper;
        this.budgetFolder = budgetFolder == null ? null : budgetFolder.orElse(null);
    }

    /** Routing predicate for the ReAct loop (built-in, never dispatcher-routed). */
    public static boolean isTraceSearchCall(String toolName) {
        return NAME.equals(toolName);
    }

    /** Definition mounted on every running FC plan (schema is static). */
    public ChatToolDef toolDef() {
        JsonNode parameters;
        try {
            parameters = mapper.readTree(PARAMETERS_JSON);
        } catch (JsonProcessingException brokenSchema) {
            throw new IllegalStateException("trace.search parameter schema must be valid JSON",
                    brokenSchema);
        }
        return new ChatToolDef(new ChatToolFunction(NAME, DESCRIPTION, parameters));
    }

    /**
     * Run one search against the core door and render the bounded previews.
     *
     * @param argumentsJson model tool_call arguments
     * @param projectId     owning project (run context, never the model)
     * @param actorId       current account (run context, never the model)
     * @param taskId        owning generation task (null = dialog context)
     */
    public ToolCallOutcome execute(String argumentsJson, long projectId, Long actorId,
                                   Long taskId) {
        JsonNode args = readArguments(argumentsJson);
        if (args == null) {
            return ToolCallOutcome.fail(NAME,
                    "Trace search arguments were not a valid JSON object. Send at least a "
                            + "keyword string, then call trace.search again.");
        }
        String source = text(args, "source");
        if (source != null && !isKnownSource(source)) {
            return ToolCallOutcome.fail(NAME,
                    "source=" + source + " is not a searchable area. Use exec, chat or all "
                            + "(or omit it to search everything).");
        }
        TraceSearchReply reply;
        try {
            reply = coreGateway.searchTrace(projectId, actorId, source, text(args, "keyword"),
                    integer(args, "caseId"), days(args), limit(args));
        } catch (ServiceException refused) {
            return ToolCallOutcome.fail(NAME, "Trace search was refused: "
                    + refused.getMessage() + " Narrow the request and call trace.search again.");
        } catch (Exception unreachable) {
            log.warn("trace search door unavailable projectId={}: {}", projectId,
                    unreachable.getMessage());
            return ToolCallOutcome.fail(NAME,
                    "Trace search is temporarily unavailable because the process store did not "
                            + "answer. Answer from what is already in the conversation, or "
                            + "retry the same call later.");
        }
        if (reply == null) {
            return ToolCallOutcome.fail(NAME,
                    "Trace search returned no answer object. Retry once; if it repeats, answer "
                            + "without process records and say the lookup did not complete.");
        }
        return ToolCallOutcome.ok(NAME, bound(render(reply), taskId, projectId));
    }

    /** Model arguments as an object node, or null for anything unusable. */
    private JsonNode readArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return null;
        }
        try {
            JsonNode parsed = mapper.readTree(argumentsJson);
            return parsed != null && parsed.isObject() ? parsed : null;
        } catch (Exception garbageBody) {
            return null;
        }
    }

    private static boolean isKnownSource(String source) {
        return "exec".equalsIgnoreCase(source) || "chat".equalsIgnoreCase(source)
                || "all".equalsIgnoreCase(source);
    }

    private static String text(JsonNode args, String field) {
        JsonNode node = args.path(field);
        return node.isTextual() && !node.asText().isBlank() ? node.asText().trim() : null;
    }

    private static Long integer(JsonNode args, String field) {
        JsonNode node = args.path(field);
        return node.isNumber() ? node.asLong() : null;
    }

    /** Look-back window clamped to the door's own range, default when absent. */
    private static Integer days(JsonNode args) {
        Long asked = integer(args, "days");
        if (asked == null) {
            return DEFAULT_DAYS;
        }
        return (int) Math.max(1L, Math.min(MAX_DAYS, asked));
    }

    /** Row cap asked by the model, null = the door's configured default. */
    private static Integer limit(JsonNode args) {
        Long asked = integer(args, "limit");
        return asked == null ? null : (int) Math.max(1L, asked);
    }

    /** Render the note plus one line block per hit (preview only, anchor last). */
    private static String render(TraceSearchReply reply) {
        StringBuilder text = new StringBuilder();
        text.append(reply.note() == null ? "" : reply.note());
        if (!reply.rows().isEmpty()) {
            int index = 1;
            for (TraceSearchHitView hit : reply.rows()) {
                text.append("\n").append(index++).append(". [")
                        .append(hit.source() == null ? "" : hit.source()).append("] ")
                        .append(zeroSafe(hit.label()))
                        .append(" | ").append(zeroSafe(hit.reference()))
                        .append(" | ").append(zeroSafe(hit.createdAt()))
                        .append("\n").append(zeroSafe(hit.preview()))
                        .append("\n   open: ").append(zeroSafe(hit.anchor()));
            }
            text.append("\nPreviews are the first characters only; open the listed page for "
                    + "the full record.");
        } else {
            text.append(" Widen the look-back window, drop the case filter, or check the "
                    + "keyword spelling, then call trace.search again.");
        }
        return text.toString();
    }

    private static String zeroSafe(String value) {
        return value == null ? "" : value;
    }

    /**
     * Single folding source: an oversized block becomes the standard head/tail
     * window with a retrieval anchor instead of a second truncator living here.
     * A missing folder (legacy wiring) keeps the core-bounded text as is.
     */
    private String bound(String content, Long taskId, long projectId) {
        if (budgetFolder == null) {
            return content;
        }
        try {
            return budgetFolder.fold(content, taskId, projectId);
        } catch (RuntimeException folderFault) {
            log.warn("trace search result folding failed: {}", folderFault.getMessage());
            return content;
        }
    }
}
