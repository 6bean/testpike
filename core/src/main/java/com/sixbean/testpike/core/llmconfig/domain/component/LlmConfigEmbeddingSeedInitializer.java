package com.sixbean.testpike.core.llmconfig.domain.component;

import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInput;
import com.sixbean.testpike.core.llmconfig.domain.service.LlmConfigService;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Factory seed for the default embedding row of tp_llm_config (R37 baseline
 * ruling: the dev database must always carry its factory data).
 *
 * <p>The row was historically hand-registered through /llm-configs (PRD v2.34,
 * model text-embedding-v4 at 1536 dims — the only Bailian model that satisfies
 * the frozen vector(1536) column of tp_knowledge_chunk). Manual registration
 * left no replay channel, so any accidental wipe stayed wiped; this seeder
 * makes the row self-healing on startup, same shape as the tp_tool seeders.
 *
 * <p>Storage compliance: the gateway master key is read from the environment
 * (LLM_API_KEY, never inlined) and goes through LlmConfigService.create, so
 * encryption, masking and the per-type default clearing stay single-sourced —
 * no plaintext credential ever reaches SQL seeds, git or logs.
 *
 * <p>Anchor = an active 1536-dim embedding row exists (the exact check of the
 * baseline ledger), NOT "table empty": rows registered by admins or other
 * batches are never duplicated or touched. Without LLM_BASE_URL configured
 * the seeder skips honestly (a row that cannot be called would fake readiness).
 */
@Component
public class LlmConfigEmbeddingSeedInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigEmbeddingSeedInitializer.class);

    /** Frozen factory shape (docs/14 §3.3 + PRD v2.34 ruling). */
    public static final String SEED_ROW_NAME = "百炼 text-embedding-v4（默认向量模型）";
    static final String PROVIDER = "dashscope-compatible";
    static final String MODEL_NAME = "text-embedding-v4";
    static final int EMBEDDING_DIMENSION = 1536;
    private static final long SEED_OPERATOR_ID = 1L;

    /**
     * Presence anchor kept byte-identical to tools/ensure_baseline.py LEDGER.
     * R93 (12-07): the anchor is any ACTIVE embedding row, not a dimension —
     * an admin who switches the vector model or parks the factory row while
     * another embedding row serves the domain must not be overruled by the
     * self-heal channel (reviving a deliberately disabled arrearage model).
     */
    private static final String PRESENCE_SQL =
            "SELECT count(*) FROM tp_llm_config "
                    + "WHERE model_type = 2 AND status = 1";

    private final LlmConfigService llmConfigService;
    private final JdbcTemplate jdbcTemplate;
    private final AuditLogService auditLogService;
    private final String gatewayBaseUrl;
    private final String gatewayApiKey;

    public LlmConfigEmbeddingSeedInitializer(
            LlmConfigService llmConfigService,
            JdbcTemplate jdbcTemplate,
            AuditLogService auditLogService,
            @Value("${LLM_BASE_URL:}") String gatewayBaseUrl,
            @Value("${LLM_API_KEY:}") String gatewayApiKey) {
        this.llmConfigService = llmConfigService;
        this.jdbcTemplate = jdbcTemplate;
        this.auditLogService = auditLogService;
        this.gatewayBaseUrl = gatewayBaseUrl;
        this.gatewayApiKey = gatewayApiKey;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int created = seedIfMissing();
            if (created > 0) {
                log.info("the default embedding-model catalog row was seeded ({} dimensions {}, gateway base taken from LLM_BASE_URL)",
                        MODEL_NAME, EMBEDDING_DIMENSION);
            }
        } catch (RuntimeException e) {
            // Seeding must never block startup; the admin page can register the row manually.
            log.warn("default embedding-model catalog seed failed (startup unaffected; register it manually on the Model Settings page): {}", e.getMessage());
        }
    }

    /**
     * Re-creates the default embedding row when the baseline anchor is missing.
     *
     * <p>Revive-first rule: when only a disabled same-name row is left (a test
     * or a manual toggle parked it with status=0), a re-create would hit the
     * duplicate-name guard and deadlock the whole baseline replay channel — the
     * milestone window proved the row stays drifted across restarts. Reviving
     * the existing row in place keeps credentials, history and the frozen shape
     * intact, so the replay channel stays self-healing.
     *
     * @return 1 when the row was seeded or revived, 0 when an active anchor
     *         already exists or no gateway endpoint is configured (idempotent,
     *         safe to call repeatedly)
     */
    public int seedIfMissing() {
        Integer present = jdbcTemplate.queryForObject(PRESENCE_SQL, Integer.class);
        if (present != null && present > 0) {
            return 0;
        }
        if (reviveDisabledFactoryRow()) {
            return 1;
        }
        if (gatewayBaseUrl == null || gatewayBaseUrl.isBlank()) {
            log.warn("LLM_BASE_URL (the OpenAI-compatible gateway base) is unset, the default embedding-model catalog row is not registered; "
                    + "after configuring it, restart core or register it on the Model Settings page");
            return 0;
        }
        String apiKey = gatewayApiKey == null || gatewayApiKey.isBlank()
                ? null : gatewayApiKey.trim();
        llmConfigService.create(SEED_OPERATOR_ID, new LlmConfigInput(
                SEED_ROW_NAME, PROVIDER, MODEL_NAME, apiKey, gatewayBaseUrl.trim(),
                1, 1,
                "默认向量模型：端点与密钥取装机配置；向量维度以本行配置为准，"
                        + "更换向量模型或调整维度后需在「知识库台账」执行「重建向量」全量重灌，"
                        + "否则检索会被维度校验拒绝",
                null, null, LlmConfigInput.TYPE_EMBEDDING, EMBEDDING_DIMENSION));
        return 1;
    }

    /**
     * Flip a disabled same-name factory row back to active. The default flag is
     * only re-armed when the embedding domain lost it entirely (same guarded
     * shape as the L2 fixture restore), so the per-type unique default index
     * can never be violated here. Each revival writes one audit row through the
     * shared ledger channel (append-only, operator = seed operator).
     *
     * @return true when a parked row was found and revived
     */
    private boolean reviveDisabledFactoryRow() {
        List<Long> parked = jdbcTemplate.queryForList(
                "SELECT id FROM tp_llm_config WHERE name = ? AND status = 0 ORDER BY id LIMIT 1",
                Long.class, SEED_ROW_NAME);
        if (parked.isEmpty()) {
            return false;
        }
        Long rowId = parked.get(0);
        jdbcTemplate.update("UPDATE tp_llm_config SET status = 1 WHERE id = ?", rowId);
        // The per-type unique index on is_default carries no status predicate,
        // so the flag check spans parked rows too: a user row that still holds
        // the default keeps it, the revived factory row stays non-default.
        jdbcTemplate.update("UPDATE tp_llm_config SET is_default = 1 WHERE id = ? AND NOT EXISTS ("
                + "SELECT 1 FROM tp_llm_config t2 "
                + "WHERE t2.model_type = 2 AND t2.is_default = 1)", rowId);
        auditLogService.record(new AuditLogInput(SEED_OPERATOR_ID, null, "llm_config",
                String.valueOf(rowId), "update", Map.of("status", 0),
                Map.of("status", 1, "mode", "factory-seed-revive")));
        log.info("Revived the parked default embedding row id={} (baseline self-heal channel)", rowId);
        return true;
    }
}
