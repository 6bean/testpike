package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.pipeline.FailureTriage;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

/**
 * Real target door of the adaptive round loop for API targets. One supervisor
 * turn arrives as a JSON object carrying the request anchor and the frozen
 * draft payload ({@code requestId}, optional {@code envId}, and {@code draft}
 * with method / urlPath / headers / body / assertions). The turn is dispatched
 * through the existing core draft-run entry and awaited to its terminal row —
 * no second dispatch face, no second environment picker, no second failure
 * judgement (R40).
 *
 * <p>Verdict mapping keeps single sources: status 1 = success, 2 = business
 * refusal (the target answered, the expectation did not hold), 4 = honest
 * skip, 3 = the shared {@link FailureTriage} classifies the run's failure text,
 * and an exhausted wait window (status still 0) is named as a timeout on the
 * same triage vocabulary. A turn that cannot be executed is answered with its
 * own class instead of a throw, so the loop records the round and the
 * supervisor can correct the next proposal.
 */
public class AdaptiveRoundTargetImpl implements AdaptiveRoundTarget {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveRoundTargetImpl.class);

    /** The target answered and the expectation held. */
    public static final String SUCCESS = "success";
    /** The target answered, but the expectation did not hold (business refusal). */
    public static final String BUSINESS_REFUSAL = "business-refusal";
    /** The run row was honestly skipped by the executor. */
    public static final String SKIPPED = "skipped";
    /** The proposal carried no executable request; nothing was dispatched. */
    public static final String INVALID_PROPOSAL = "invalid-proposal";

    /** Default wait window for one run to reach a terminal row. */
    public static final long DEFAULT_AWAIT_CAP_MS = 120_000L;

    /** Poll interval of the wait window (matches the executor await door). */
    public static final long DEFAULT_POLL_INTERVAL_MS = 2_000L;

    /** Bound of the failure/assertion excerpt kept in the answer summary. */
    static final int ANSWER_EXCERPT_MAX_CHARS = 600;

    private final CoreGateway gateway;

    private final ObjectMapper mapper;

    private final long awaitCapMs;

    private final long pollIntervalMs;

    public AdaptiveRoundTargetImpl(CoreGateway gateway) {
        this(gateway, new ObjectMapper(), DEFAULT_AWAIT_CAP_MS, DEFAULT_POLL_INTERVAL_MS);
    }

    public AdaptiveRoundTargetImpl(CoreGateway gateway, ObjectMapper mapper,
                                   long awaitCapMs, long pollIntervalMs) {
        this.gateway = gateway;
        this.mapper = mapper;
        this.awaitCapMs = awaitCapMs;
        this.pollIntervalMs = pollIntervalMs;
    }

    @Override
    public AdaptiveRoundAnswer probe(long projectId, String proposal) {
        JsonNode turn = parse(proposal);
        if (turn == null || !turn.isObject()) {
            return new AdaptiveRoundAnswer(
                    "proposal was not a JSON request object; answer one JSON object with requestId "
                            + "and a draft carrying method/urlPath/headers/body",
                    INVALID_PROPOSAL);
        }
        long requestId = turn.path("requestId").asLong(0L);
        if (requestId <= 0L) {
            return new AdaptiveRoundAnswer(
                    "proposal carried no requestId; anchor the turn on the request under exploration",
                    INVALID_PROPOSAL);
        }
        JsonNode draft = turn.path("draft");
        String method = draft.path("method").asText("").trim();
        String urlPath = draft.path("urlPath").asText("").trim();
        if (!draft.isObject() || method.isEmpty() || urlPath.isEmpty()) {
            return new AdaptiveRoundAnswer(
                    "proposal draft must be an object with method and urlPath; nothing was dispatched",
                    INVALID_PROPOSAL);
        }
        Long envId = envIdOf(projectId, turn);
        if (envId == null) {
            return new AdaptiveRoundAnswer(
                    "no non-production environment with a base URL exists for this project; "
                            + "add one on the project environment page",
                    INVALID_PROPOSAL);
        }
        CoreGateway.ApiRunBrief created;
        try {
            created = gateway.createDraftRun(requestId, envId, draft.toString());
        } catch (ServiceException refusal) {
            // The core form gate refuses a draft it could never judge (single-source
            // refusal type of the dispatch door). The turn keeps its own class and
            // carries the wording back, so the supervisor corrects the next proposal
            // instead of the whole round collapsing into a container error.
            String text = refusal.getMessage() == null ? "" : refusal.getMessage().trim();
            log.info("adaptive round draft refused projectId={} requestId={} msg={}",
                    projectId, requestId, excerpt(text));
            return new AdaptiveRoundAnswer(
                    "the dispatch door refused this draft before any run was created; "
                            + "nothing was dispatched. it answered: " + excerpt(text),
                    INVALID_PROPOSAL);
        }
        if (created == null || created.id() <= 0L) {
            return new AdaptiveRoundAnswer("draft dispatch returned no run row", INVALID_PROPOSAL);
        }
        CoreGateway.ApiRunBrief done = gateway.awaitApiRun(created.id(), awaitCapMs, pollIntervalMs);
        if (done == null) {
            done = created;
        }
        AdaptiveRoundAnswer answer = new AdaptiveRoundAnswer(
                summary(created.id(), done), classificationOf(done));
        log.info("adaptive round probe projectId={} requestId={} runId={} status={} class={}",
                projectId, requestId, created.id(), done.status(), answer.classification());
        return answer;
    }

    /** Explicit envId wins; otherwise the project's existing picker decides. */
    private Long envIdOf(long projectId, JsonNode turn) {
        if (turn.hasNonNull("envId")) {
            long explicit = turn.get("envId").asLong(0L);
            return explicit > 0L ? explicit : null;
        }
        CoreGateway.EnvBrief env = gateway.pickProjectEnv(projectId);
        return env == null ? null : env.id();
    }

    /**
     * Run row to the carried failure class. Status 3 and the wait-window
     * overflow both ride the shared triage so the adaptive loop and the stall
     * guard speak one vocabulary; unknown statuses fall to the same triage.
     */
    static String classificationOf(CoreGateway.ApiRunBrief run) {
        if (run == null) {
            return FailureTriage.ENVIRONMENT;
        }
        return switch (run.status()) {
            case 1 -> SUCCESS;
            case 2 -> BUSINESS_REFUSAL;
            case 4 -> SKIPPED;
            case 3 -> FailureTriage.classify(run.errorMsg());
            default -> FailureTriage.classify("timed out waiting for the run to reach a terminal status");
        };
    }

    /** Observable answer the coverage checker reconciles against. */
    private String summary(long runId, CoreGateway.ApiRunBrief done) {
        StringBuilder text = new StringBuilder();
        text.append("run ").append(runId).append(" status=").append(done.status());
        if (done.status() == 0) {
            text.append("; timed out waiting for a terminal status");
        }
        if (done.assertDetail() != null && !done.assertDetail().isBlank()) {
            text.append("; assertions: ").append(excerpt(done.assertDetail()));
        }
        if (done.errorMsg() != null && !done.errorMsg().isBlank()) {
            text.append("; error: ").append(excerpt(done.errorMsg()));
        }
        return text.toString();
    }

    private JsonNode parse(String proposal) {
        if (proposal == null || proposal.isBlank()) {
            return null;
        }
        String text = proposal.trim();
        String unquoted = stripFence(text);
        try {
            return mapper.readTree(unquoted);
        } catch (Exception e) {
            // Bounded log only: a proposal is model output, never a credential source.
            log.info("adaptive round proposal is not JSON ({} chars, head={})",
                    text.length(), text.substring(0, Math.min(60, text.length()))
                            .toLowerCase(Locale.ROOT));
            return null;
        }
    }

    /** Tolerates a fenced JSON block, the one formatting drift models still emit. */
    private static String stripFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        int firstLine = text.indexOf('\n');
        int closing = text.lastIndexOf("```");
        if (firstLine < 0 || closing <= firstLine) {
            return text;
        }
        return text.substring(firstLine + 1, closing).trim();
    }

    private static String excerpt(String value) {
        String oneLine = value.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= ANSWER_EXCERPT_MAX_CHARS
                ? oneLine : oneLine.substring(0, ANSWER_EXCERPT_MAX_CHARS) + "…";
    }
}
