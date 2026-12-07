package com.sixbean.testpike.core.llmconfig.domain.component;

import com.sixbean.testpike.core.llmconfig.api.dto.LlmCatalogConsistencyReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Startup wiring of the catalog consistency probe : once the
 * application is ready, run the probe and fold any finding into warning
 * lines that name where to look (menu path + column), never values —
 * the closed-state guidance posture of the default-on ruling.
 *
 * <p>Read-only verdicts with failure folding: any probe-side exception
 * (database unreachable etc.) becomes one warning line and never blocks
 * startup — the self-check is an observation surface, not a precondition
 * gate for booting.
 */
@Component
public class LlmCatalogStartupCheck {

    private static final Logger log = LoggerFactory.getLogger(LlmCatalogStartupCheck.class);

    /** Guidance target = the llm-configs menu leaf under system settings
     * (routes.ts). Log-plane text stays English per the content-language
     * split; the leaf is named in its shipped English locale form. Model
     * names echoed into these lines are user-registered catalog rows (the
     * product itself binds to no vendor model). */
    private static final String GUIDE = "review this row on System settings -> LLM Configs";

    private final LlmCatalogConsistencyProbe probe;

    public LlmCatalogStartupCheck(LlmCatalogConsistencyProbe probe) {
        this.probe = probe;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void runOnStartup() {
        LlmCatalogConsistencyReport report;
        try {
            report = probe.checkFromEnvironment();
        } catch (RuntimeException probeFailure) {
            log.warn("model catalog self-check did not finish ({}), this boot skips the check",
                    probeFailure.getClass().getSimpleName());
            return;
        }
        if (!report.hasIssues()) {
            return;
        }
        if (report.catalogEmpty()) {
            log.warn("the model catalog is empty: no enabled generation model exists, AI features will be unavailable. {}", GUIDE);
            return;
        }
        if (!report.uncalibratedModels().isEmpty()) {
            log.warn("the following generation models still carry the default flat prompt limit (prompt_limit_tokens), "
                    + "extraction budgets will run on the conservative fallback window: {}. {}. Enter the input window published by the model vendor.",
                    report.uncalibratedModels(), GUIDE);
        }
        if (!report.envMismatches().isEmpty()) {
            log.warn("the default generation model disagrees with the install environment variables (names only, never values): {}. {}. "
                    + "Align the page selection with LLM_MODEL/LLM_BASE_URL/LLM_API_KEY.",
                    report.envMismatches(), GUIDE);
        }
    }
}
