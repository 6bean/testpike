package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.aiservice.llm.pipeline.BehaviorKernelAssembly;
import com.sixbean.testpike.common.exception.ServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Executes the model-driven rows of the variant strategy catalog through the
 * shared LLM fallback chain (single HTTP hop, project routing and timeout
 * policy stay owned by that chain — no per-strategy client here, R40/R56).
 *
 * <p>Registry posture: the two shipped strategies (synonym rewrite,
 * multi-language) are pure prompt rows — a new model-driven strategy that
 * reuses this prompt shape only adds a catalog row with its own instruction
 * and switch key, no code change. Deterministic rows stay owned by
 * {@link DeterministicVariantEngine}; this class never rewrites them (and the
 * deterministic engine refuses model rows back), so there is exactly one
 * executor per strategy kind.
 *
 * <p>Switch posture (R32/R34 shipped-default family): every model-driven row
 * declares an enabledKey read from sys config. A missing, blank or illegal
 * value keeps the strategy ON (illegal values warn naming the key); only the
 * honest off spellings close it. The refusal of a closed switch names the key
 * literally and points at the settings page, so the operator always knows
 * where to reopen it (R63 three-element guidance).
 */
@Component
public class LlmVariantStrategyExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(LlmVariantStrategyExecutor.class);

    /** Literal repair entry shown to the operator in the refusal. */
    static final String SETTINGS_PATH = "System settings - Parameter configuration";

    /**
     * Conservative contract body of this leg (used when no per-strategy
     * instruction is registered): the rewrite must keep meaning, entities and
     * numbers. The shared kernel clause leads the assembled head.
     */
    static final String EXPANSION_CONTRACT = "Rewrite the evaluation question below with "
            + "different wording while keeping its exact meaning, entities and numbers.";

    private static final String OUTPUT_RULES = "\n\nOutput rules: reply with the rewritten "
            + "question only - no explanation, no quotes, no markdown fences.";

    private final VariantStrategyCatalog catalog;
    private final CoreGateway coreGateway;
    private final LlmFallbackChain chain;

    public LlmVariantStrategyExecutor(VariantStrategyCatalog catalog,
                                      CoreGateway coreGateway,
                                      LlmFallbackChain chain) {
        this.catalog = catalog;
        this.coreGateway = coreGateway;
        this.chain = chain;
    }

    /** True when the code is registered and model-driven; never claims deterministic rows. */
    public boolean supports(String strategyCode) {
        VariantStrategy strategy = catalog.find(strategyCode);
        return strategy != null && VariantStrategy.KIND_LLM.equals(strategy.kind());
    }

    /**
     * Rewrites one sample question through the registered model-driven
     * strategy. The expected answer always passes through untouched - the
     * variant only perturbs the question wording/language, and the judge
     * scores semantic agreement, so shifting the reference answer here would
     * invent a second truth source.
     *
     * @throws ServiceException when the strategy switch is honestly off or the
     *         model returned blank/unchanged text (both name the strategy and
     *         the repair entry, never fail silently)
     * @throws IllegalArgumentException for unknown codes or deterministic rows
     *         (message lists the registered model-driven codes)
     */
    public VariantOutcome expand(String strategyCode, String input, String expected,
                                 long projectId, Long userId) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Variant expansion needs a non-blank source "
                    + "question for strategy \"" + strategyCode + "\"; nothing was rewritten");
        }
        VariantStrategy strategy = catalog.find(strategyCode);
        if (strategy == null) {
            throw new IllegalArgumentException("Unknown variant strategy \"" + strategyCode
                    + "\" -- model-driven strategies are: " + String.join(", ", modelDrivenCodes())
                    + "; register a new code in judge/variant-strategy-catalog.json first");
        }
        if (strategy.deterministic()) {
            throw new IllegalArgumentException("Variant strategy \"" + strategy.code()
                    + "\" is deterministic and executes on DeterministicVariantEngine; "
                    + "this channel only runs model-driven rows");
        }
        requireOpen(strategy);
        ChatCompletionRequest request = ChatCompletionRequest.of(null,
                List.of(new ChatMessage("system", buildHead(strategy)),
                        new ChatMessage("user", "Original question:\n" + input)));
        LlmChatResult reply = chain.chat(request, projectId,
                new LlmFallbackNotice(userId, projectId, "variant-expansion:" + strategy.code()),
                false);
        String text = reply == null || reply.content() == null ? "" : reply.content().strip();
        if (text.isEmpty() || text.equals(input.strip())) {
            throw new ServiceException("Variant strategy \"" + strategy.code()
                    + "\" returned blank or unchanged question text, so no variant sample was "
                    + "produced - retry the expansion or switch to a deterministic strategy");
        }
        return new VariantOutcome(strategy.code(), text, expected);
    }

    /** Fail-soft ON read: missing/blank/illegal stay open, only false/0 close. */
    private void requireOpen(VariantStrategy strategy) {
        String raw = coreGateway.getSysConfig(strategy.enabledKey());
        if (raw != null && !raw.isBlank() && !SysConfigBooleans.isLegal(raw)) {
            LOG.warn("K8 {}={} invalid (allowed: true/false), treated as shipped default enabled",
                    strategy.enabledKey(), raw);
        }
        if (!SysConfigBooleans.parse(raw, true)) {
            throw new ServiceException("Variant strategy \"" + strategy.code()
                    + "\" is switched off - reopen it on the " + SETTINGS_PATH
                    + " page under key " + strategy.enabledKey() + ", then submit the expansion again");
        }
    }

    /**
     * System head of one expansion: the shared behaviour-kernel clause leads,
     * then the registered per-strategy instruction (when it differs from the
     * conservative contract), and this leg's output rules stay appended as the
     * domain suffix so the single-line answer shape is unchanged. Content
     * fidelity governs this leg — the rewrite keeps the question's own
     * language — so the head carries no output-language clause (the
     * six-argument clause door).
     */
    private static String buildHead(VariantStrategy strategy) {
        Object instruction = strategy.params() == null ? null : strategy.params().get("instruction");
        String directive = instruction == null || instruction.toString().isBlank()
                ? EXPANSION_CONTRACT
                : instruction.toString();
        String head = BehaviorKernelAssembly.prefixKernelClause(EXPANSION_CONTRACT);
        if (!directive.equals(EXPANSION_CONTRACT)) {
            head = head + "\n\nStrategy instruction: " + directive;
        }
        return head + OUTPUT_RULES;
    }

    private List<String> modelDrivenCodes() {
        List<String> codes = new ArrayList<>();
        for (VariantStrategy row : catalog.strategies()) {
            if (VariantStrategy.KIND_LLM.equals(row.kind())) {
                codes.add(row.code());
            }
        }
        return codes;
    }
}
