package com.sixbean.testpike.core.llmconfig.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigBrief;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInfo;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigProjection;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeDraftInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeReceipt;
import com.sixbean.testpike.core.llmconfig.api.dto.ProjectLlmConfigInfo;
import com.sixbean.testpike.core.llmconfig.domain.component.GoldenRebindReplayTrigger;
import com.sixbean.testpike.core.llmconfig.domain.component.LlmProbeRateGuard;
import com.sixbean.testpike.core.llmconfig.domain.service.LlmConfigService;
import com.sixbean.testpike.core.llmconfig.infrastructure.remote.client.LlmProbeClient;
import com.sixbean.testpike.core.common.domain.component.AfterCommitExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import com.sixbean.testpike.core.audit.domain.component.AuditLogContext;
import com.sixbean.testpike.core.audit.domain.component.AuditSnapshot;


@Service
public class LlmConfigServiceImpl implements LlmConfigService {

    private static final Logger log = LoggerFactory.getLogger(LlmConfigServiceImpl.class);

    private static final String COLUMNS = """
            id, name, provider, model_name, api_key, base_url, status, is_default, description,
            prompt_limit_tokens, tokenizer_family, model_type, embedding_dimension
            """;

 
    private static final String BRIEF_COLUMNS = """
            id, name, provider, model_name, api_key, base_url, prompt_limit_tokens, tokenizer_family,
            model_type, embedding_dimension, cache_hint, structured_output
            """;

    private final JdbcTemplate jdbcTemplate;
    private final org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate namedJdbc;
    private final ConfigCipher configCipher;
    private final AfterCommitExecutor afterCommitExecutor;
    private final GoldenRebindReplayTrigger rebindReplayTrigger;
    private final LlmProbeClient probeClient;
    private final LlmProbeRateGuard probeRateGuard;
    private final SystemConfigReader configReader;

    public LlmConfigServiceImpl(JdbcTemplate jdbcTemplate, ConfigCipher configCipher,
                                AfterCommitExecutor afterCommitExecutor,
                                GoldenRebindReplayTrigger rebindReplayTrigger,
                                LlmProbeClient probeClient, LlmProbeRateGuard probeRateGuard,
                                SystemConfigReader configReader) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedJdbc = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbcTemplate);
        this.configCipher = configCipher;
        this.afterCommitExecutor = afterCommitExecutor;
        this.rebindReplayTrigger = rebindReplayTrigger;
        this.probeClient = probeClient;
        this.probeRateGuard = probeRateGuard;
        this.configReader = configReader;
    }

    @Override
    public List<LlmConfigInfo> list(Integer modelType) {
        StringBuilder sql = new StringBuilder("SELECT ").append(COLUMNS)
                .append(" FROM tp_llm_config");
        java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
        if (modelType != null) {
            sql.append(" WHERE model_type = :modelType");
            params.put("modelType", modelType);
        }
        sql.append(" ORDER BY is_default DESC, id");
        return namedJdbc.query(sql.toString(), params, this::mapInfo);
    }

    @Override
    public LlmConfigInfo get(long id) {
        return jdbcTemplate.query("SELECT " + COLUMNS + " FROM tp_llm_config WHERE id = ?",
                this::mapInfo, id).stream().findFirst().orElse(null);
    }

    @Override
    public LlmConfigProjection projection(long id) {
        LlmConfigInfo row = get(id);
        if (row == null) {
            // Dangling-binding surfacing (YK batch): the refusal names the id and where to fix it.
            throw new ServiceException("模型配置 id=" + id + " 不存在，可在「大模型配置」页（/llm-configs）" // no-cjk-keep: zh user-facing message pending locale-key migration
                    + "核对 id 或从列表中选择要查看的配置", BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.crud.view_missing", id); // no-cjk-keep: zh user-facing message pending locale-key migration
        }
        return LlmConfigProjection.from(row);
    }

    @Override
    @Transactional
    @Audit(objectType = "llm_config", action = "create", objectId = "#result?.id", after = "#result")
    public LlmConfigInfo create(Long operatorId, LlmConfigInput input) {
        validate(input, null);
        Long exists = jdbcTemplate.query("SELECT id FROM tp_llm_config WHERE name = ?",
                rs -> rs.next() ? rs.getLong(1) : null, input.name().trim());
        if (exists != null) {
            throw new ServiceException("模型名称 " + input.name().trim() + " 已存在——请改用其它名称后重新保存；"
                    + "确需改动同名记录可前往「大模型配置」列表对该行点「编辑」", BizErrorCode.RESOURCE_CONFLICT).withMessageKey("llmconfig.crud.name_taken_create", input.name().trim());
        }
        if (input.isDefault() == 1) {
            clearDefaultInDomain(input.modelTypeOrDefault());
        }
        String storedKey = input.apiKey() == null || input.apiKey().isBlank()
                ? null : configCipher.encrypt(input.apiKey().trim());
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO tp_llm_config (name, provider, model_name, api_key, base_url, status, is_default, description, created_by, prompt_limit_tokens, tokenizer_family, model_type, embedding_dimension)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, input.name().trim(), input.provider().trim(), input.modelName().trim(),
                storedKey, input.baseUrl(), input.status(), input.isDefault(), input.description(), operatorId,
                input.promptLimitOrDefault(), input.tokenizerFamilyOrDefault(),
                input.modelTypeOrDefault(), input.embeddingDimension());
        return get(id);
    }

    @Override
    @Transactional
    @Audit(objectType = "llm_config", action = "update", objectId = "#id", after = "#result")
    public LlmConfigInfo update(Long operatorId, long id, LlmConfigInput input) {
        LlmConfigInfo current = get(id);
        AuditLogContext.setBefore(AuditSnapshot.snapshot(current));
        if (current == null) {
            throw new ServiceException("大模型配置不存在（id " + id + "）——请刷新「大模型配置」列表后"
                    + "重新选择目标行再编辑", BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.crud.update_row_missing", id);
        }
        validate(input, id);
        Long exists = jdbcTemplate.query("SELECT id FROM tp_llm_config WHERE name = ? AND id <> ?",
                rs -> rs.next() ? rs.getLong(1) : null, input.name().trim(), id);
        if (exists != null) {
            throw new ServiceException("模型名称 " + input.name().trim() + " 已存在——请改回原名称或换新名称后重新保存；"
                    + "同名记录可在「大模型配置」列表核对后处理", BizErrorCode.RESOURCE_CONFLICT).withMessageKey("llmconfig.crud.name_taken_update", input.name().trim());
        }
        if (input.isDefault() == 1 && current.isDefault() != 1) {
            clearDefaultInDomain(input.modelTypeOrDefault());
        }
        String storedKey = input.apiKey() == null || input.apiKey().isBlank()
                ? current.apiKeyMasked() == null ? null
                : jdbcTemplate.queryForObject("SELECT api_key FROM tp_llm_config WHERE id = ?",
                        String.class, id)
                : configCipher.encrypt(input.apiKey().trim());
        jdbcTemplate.update("""
                UPDATE tp_llm_config SET name = ?, provider = ?, model_name = ?, api_key = ?,
                       base_url = ?, status = ?, is_default = ?, description = ?, updated_at = now(),
                       prompt_limit_tokens = ?, tokenizer_family = ?, model_type = ?, embedding_dimension = ?
                WHERE id = ?
                """, input.name().trim(), input.provider().trim(), input.modelName().trim(),
                storedKey, input.baseUrl(), input.status(), input.isDefault(), input.description(),
                input.promptLimitOrDefault(), input.tokenizerFamilyOrDefault(),
                input.modelTypeOrDefault(), input.embeddingDimension(), id);
        return get(id);
    }

    @Override
    @Transactional
    @Audit(objectType = "llm_config", action = "delete", objectId = "#id")
    public void delete(long id) {
        if (get(id) == null) {
            throw new ServiceException("大模型配置不存在（id " + id + "）——请刷新「大模型配置」列表，"
                    + "确认该行是否已被删除", BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.crud.delete_row_missing", id);
        }
        Integer refCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_project WHERE llm_config_id = ?", Integer.class, id);
        if (refCount != null && refCount > 0) {
            throw new ServiceException("该模型已被 " + refCount + " 个项目选用，请先解除选用或停用——"
                    + "可在各项目「详情」页的「大模型」页签把「当前模型」改为其它模型并点「保存模型配置」",
                    BizErrorCode.RESOURCE_CONFLICT).withMessageKey("llmconfig.crud.delete_in_use", refCount);
        }
        // Concurrency note: the refCount guard above and the DELETE are not one
        // serialized transaction, so a bind that lands between the two statements
        // can still dangle. Bind writes validate existence, and the read
        // projection exposes configRowMissing; historical dangling rows are
        // surfaced only through the offline ledger (no silent cleanup). Test
        // fixtures must never raw-delete tp_llm_config rows without releasing
        // their bindings first — bypass deletes are the physical source of the
        // dangling rows this guard cannot cover.
        jdbcTemplate.update("DELETE FROM tp_llm_config WHERE id = ?", id);
    }

    @Override
    public ProjectLlmConfigInfo getProjectConfig(long projectId) {
        return jdbcTemplate.query("""
                SELECT p.llm_config_id, c.name,
                       CASE WHEN p.llm_config_id IS NOT NULL AND c.id IS NULL THEN TRUE ELSE FALSE END
                FROM tp_project p LEFT JOIN tp_llm_config c ON c.id = p.llm_config_id
                WHERE p.id = ?
                """, (ResultSetExtractor<ProjectLlmConfigInfo>) rs -> {
            if (!rs.next()) {
                return null;
            }
            return new ProjectLlmConfigInfo(
                    (Long) rs.getObject(1), rs.getString(2), rs.getBoolean(3));
        }, projectId);
    }

    @Override
    @Transactional
    @Audit(objectType = "project", action = "llm_config_change", objectId = "#projectId", after = "#result")
    public ProjectLlmConfigInfo updateProjectConfig(Long operatorId, long projectId, Long llmConfigId) {
        Boolean projectExists = jdbcTemplate.query("SELECT 1 FROM tp_project WHERE id = ?",
                (ResultSetExtractor<Boolean>) rs -> rs.next(), projectId);
        if (projectExists == null || !projectExists) {
            throw new ServiceException("项目不存在（id " + projectId + "）——请到「项目管理」确认该项目未被删除，"
                    + "重新进入该项目后再选择模型", BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.bind.project_missing", projectId);
        }
        // Route change detection for the golden replay fan-out :
        // effective route = explicit selection, else the system generation
        // default — captured before and after so bind/unbind/swap all compare
        // against what the project actually sent on the wire.
        String routeBefore = effectiveRouteName(projectId);
        if (llmConfigId == null) {
            jdbcTemplate.update("UPDATE tp_project SET llm_config_id = NULL, updated_at = now() WHERE id = ?",
                    projectId);
        } else {
            LlmConfigInfo model = get(llmConfigId);
            if (model == null) {
                throw new ServiceException("大模型配置不存在（id " + llmConfigId + "）——请在「大模型」页签的"
                        + "「当前模型」下拉重新选择清单内模型", BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.bind.config_missing", llmConfigId);
            }
            if (model.status() != 1) {
                throw new ServiceException("该模型已停用，请启用后再选用——可在「大模型配置」页对该行点「编辑」，"
                        + "在弹窗把「状态」切为「启用」并保存", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.bind.model_disabled");
            }
            if (model.modelType() != LlmConfigInput.TYPE_GENERATION) {
                throw new ServiceException("仅生成类型模型可作为项目生成模型，embedding 与视觉模型不可选用——" // no-cjk-keep: zh user-facing message pending locale-key migration
                        + "「当前模型」下拉只选「模型类型」为「生成模型」的行" // no-cjk-keep: zh user-facing message pending locale-key migration
                        + "（可先在列表筛选处选择「生成模型」再重试本页）", // no-cjk-keep: zh user-facing message pending locale-key migration
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.bind.embedding_not_allowed");
            }
            jdbcTemplate.update("UPDATE tp_project SET llm_config_id = ?, updated_at = now() WHERE id = ?",
                    llmConfigId, projectId);
        }
        ProjectLlmConfigInfo result = getProjectConfig(projectId);
        String routeAfter = effectiveRouteName(projectId);
        if (!java.util.Objects.equals(routeBefore, routeAfter)) {
            // Fire after commit on a daemon thread (trigger owns the threading):
            // no model token burns inside the save transaction, and a dispatch
            // failure never propagates back into the human save (offline
            // replay posture, adjudication ).
            afterCommitExecutor.execute(() -> {
                try {
                    rebindReplayTrigger.onProjectRouteChanged(projectId, routeBefore, routeAfter);
                } catch (Exception dispatchFailure) {
                    log.warn("golden rebind replay dispatch failed for project {} ({})",
                            projectId, dispatchFailure.getMessage());
                }
            });
        }
        return result;
    }

    /** Route name the project actually sends on the wire (selection, else system default; null = none). */
    private String effectiveRouteName(long projectId) {
        LlmConfigBrief brief = resolveProjectBrief(projectId);
        return brief == null ? null : brief.name();
    }

    @Override
    public LlmConfigBrief resolveProjectBrief(long projectId) {
        Long configId = jdbcTemplate.query("SELECT llm_config_id FROM tp_project WHERE id = ?",
                (ResultSetExtractor<Long>) rs -> rs.next() ? (Long) rs.getObject(1) : null, projectId);
        String source = LlmConfigBrief.SOURCE_PROJECT;
        if (configId == null) {
            Long defaultId = jdbcTemplate.query("SELECT id FROM tp_llm_config WHERE is_default = 1 AND status = 1 AND model_type = " + LlmConfigInput.TYPE_GENERATION,
                    (ResultSetExtractor<Long>) rs -> rs.next() ? rs.getLong(1) : null);
            configId = defaultId;
            source = LlmConfigBrief.SOURCE_DEFAULT;
        }
        if (configId == null) {
            return null;
        }
        Long finalConfigId = configId;
        String finalSource = source;
        return jdbcTemplate.query("SELECT " + BRIEF_COLUMNS + "\n"
                + "FROM tp_llm_config WHERE id = ?", (ResultSetExtractor<LlmConfigBrief>) rs -> {
            if (!rs.next()) {
                return null;
            }
            return mapBrief(rs, finalSource);
        }, finalConfigId);
    }

    @Override
    public List<LlmConfigBrief> listEnabledBriefs() {
        return listEnabledBriefs(LlmConfigInput.TYPE_GENERATION);
    }

    @Override
    public List<LlmConfigBrief> listEnabledBriefs(Integer modelType) {
        java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
        StringBuilder sql = new StringBuilder("SELECT ").append(BRIEF_COLUMNS)
                .append("\nFROM tp_llm_config WHERE status = 1");
        if (modelType != null) {
            sql.append(" AND model_type = :modelType");
            params.put("modelType", modelType);
        }
        sql.append("\nORDER BY is_default DESC, id");
        return namedJdbc.query(sql.toString(), params,
                (rs, rowNum) -> mapBrief(rs, LlmConfigBrief.SOURCE_DEFAULT));
    }

    @Override
    public LlmConfigBrief resolveProjectEmbeddingBrief(long projectId) {
        Long configId = jdbcTemplate.query("SELECT embedding_config_id FROM tp_project WHERE id = ?",
                (ResultSetExtractor<Long>) rs -> rs.next() ? (Long) rs.getObject(1) : null, projectId);
        String source = LlmConfigBrief.SOURCE_PROJECT;
        if (configId == null) {
            Long defaultId = jdbcTemplate.query("SELECT id FROM tp_llm_config WHERE is_default = 1 AND status = 1 AND model_type = "
                            + LlmConfigInput.TYPE_EMBEDDING,
                    (ResultSetExtractor<Long>) rs -> rs.next() ? rs.getLong(1) : null);
            configId = defaultId;
            source = LlmConfigBrief.SOURCE_DEFAULT;
        }
        if (configId == null) {
            return null;
        }
        Long finalConfigId = configId;
        String finalSource = source;
        return jdbcTemplate.query("SELECT " + BRIEF_COLUMNS + "\n"
                + "FROM tp_llm_config WHERE id = ?", (ResultSetExtractor<LlmConfigBrief>) rs -> {
            if (!rs.next()) {
                return null;
            }
            return mapBrief(rs, finalSource);
        }, finalConfigId);
    }

    
    /** K8 whole-call probe budget key (draft-config trial run; factory 60s, named R56 exemption). */
    static final String PROBE_TIMEOUT_KEY = "llm.probe.timeout-seconds";
    static final int PROBE_TIMEOUT_DEFAULT = 60;
    static final int PROBE_TIMEOUT_MIN = 1;
    static final int PROBE_TIMEOUT_MAX = 600;

    @Override
    @Audit(objectType = "llm_config", action = "probe", objectId = "#draft?.configId()")
    public LlmProbeReceipt probeDraft(Long operatorId, LlmProbeDraftInput draft) {
        probeRateGuard.acquire(operatorId);
        if (draft == null) {
            throw new ServiceException("The probe request carried no draft config — open the "
                    + "model config dialog, fill the fields and click test again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.probe.no_draft");
        }
        String apiKey = draft.apiKey() == null ? "" : draft.apiKey().trim();
        if (draft.configId() != null) {
            if (get(draft.configId()) == null) {
                throw new ServiceException("The model config row id " + draft.configId()
                        + " no longer exists — refresh the LLM configs list and pick a live row, "
                        + "or open the create dialog to set up a new config",
                        BizErrorCode.NOT_FOUND).withMessageKey("llmconfig.probe.row_gone", draft.configId());
            }
            if (apiKey.isEmpty()) {
                String storedCipher = jdbcTemplate.queryForObject(
                        "SELECT api_key FROM tp_llm_config WHERE id = ?", String.class,
                        draft.configId());
                if (storedCipher == null || storedCipher.isBlank()) {
                    throw new ServiceException("The saved row (id " + draft.configId()
                            + ") carries no API key — enter the key into the API Key field of "
                            + "the dialog before testing", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.probe.no_stored_key", draft.configId());
                }
                apiKey = configCipher.decrypt(storedCipher);
            }
        } else if (apiKey.isEmpty()) {
            throw new ServiceException("The API key field of this unsaved draft is empty — "
                    + "enter the key into the API Key field of the dialog and test again, or "
                    + "save the row first and run the test from the row's edit dialog so the "
                    + "stored key is used", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.probe.draft_key_empty");
        }
        String modelTypeToken = probeModelTypeToken(draft.modelType());
        Integer declaredDimension = draft.embeddingDimension();
        if (declaredDimension != null
                && (declaredDimension < LlmConfigInput.EMBEDDING_DIM_MIN
                        || declaredDimension > LlmConfigInput.EMBEDDING_DIM_MAX)) {
            throw new ServiceException("The draft's embedding dimension " + declaredDimension
                    + " is outside the accepted range " + LlmConfigInput.EMBEDDING_DIM_MIN
                    + "~" + LlmConfigInput.EMBEDDING_DIM_MAX + " — set the vector dimension "
                    + "field of the dialog to an integer inside that range and test again",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.probe.dim_range",
                    LlmConfigInput.EMBEDDING_DIM_MIN, LlmConfigInput.EMBEDDING_DIM_MAX,
                    declaredDimension);
        }
        int timeoutSeconds = Math.max(PROBE_TIMEOUT_MIN, Math.min(PROBE_TIMEOUT_MAX,
                configReader.getInt(PROBE_TIMEOUT_KEY, PROBE_TIMEOUT_DEFAULT)));
        return probeClient.runProbe(trimOrEmpty(draft.baseUrl()), apiKey,
                trimOrEmpty(draft.modelName()), trimOrEmpty(draft.provider()),
                modelTypeToken, timeoutSeconds, declaredDimension);
    }

    private static String trimOrEmpty(String raw) {
        return raw == null ? "" : raw.trim();
    }

    /** Tri-state token map for the draft trial run leg: type 3 rides the
     *  multimodal chat face, type 2 the embeddings face, anything else plain chat. */
    private static String probeModelTypeToken(Integer modelType) {
        if (modelType != null && modelType == LlmConfigInput.TYPE_VISUAL) {
            return "vision";
        }
        if (modelType != null && modelType == LlmConfigInput.TYPE_EMBEDDING) {
            return "embedding";
        }
        return "chat";
    }

    private LlmConfigBrief mapBrief(ResultSet rs, String source) throws SQLException {
        String cipher = rs.getString(5);
        // cache_hint is SMALLINT 0/1; getObject keeps a null-safe read so a
        // column-less legacy row cannot be silently turned into "disabled".
        Object hint = rs.getObject(11);
        Boolean cacheHint = hint == null ? null : ((Number) hint).intValue() == 1;
        // structured_output shares the same null-safe read semantics:
        // a legacy column-less source reads null = capable, never "disabled".
        Object so = rs.getObject(12);
        Boolean structuredOutput = so == null ? null : ((Number) so).intValue() == 1;
        return new LlmConfigBrief(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), cipher == null ? null : configCipher.decrypt(cipher),
                rs.getString(6), source, rs.getInt(7), rs.getString(8),
                rs.getInt(9), (Integer) rs.getObject(10), cacheHint, structuredOutput);
    }

    private void validate(LlmConfigInput input, Long selfId) {
        if (input.name() == null || input.name().trim().isEmpty() || input.name().trim().length() > 100) {
            throw new ServiceException("模型名称不能为空且不超过 100 字（当前 "
                    + (input.name() == null ? 0 : input.name().trim().length()) + " 字）——"
                    + "请在「模型名称」改填 1~100 字的名称后重新保存（正确写法：如 deepseek-main）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.name", (input.name() == null ? 0 : input.name().trim().length()));
        }
        if (input.provider() == null || input.provider().trim().isEmpty()
                || input.provider().trim().length() > 50) {
            throw new ServiceException("供应商不能为空且不超过 50 字（当前 "
                    + (input.provider() == null ? 0 : input.provider().trim().length()) + " 字）——"
                    + "请在「供应商」改填不超过 50 字的取值后重新保存（正确写法：如 DeepSeek）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.provider", (input.provider() == null ? 0 : input.provider().trim().length()));
        }
        if (input.modelName() == null || input.modelName().trim().isEmpty()
                || input.modelName().trim().length() > 100) {
            throw new ServiceException("模型名不能为空且不超过 100 字（当前 "
                    + (input.modelName() == null ? 0 : input.modelName().trim().length()) + " 字）——"
                    + "请在「模型名」改填不超过 100 字的取值（正确写法：如 deepseek-chat / gpt-4o-mini）",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.model_name", (input.modelName() == null ? 0 : input.modelName().trim().length()));
        }
        if (input.status() != 0 && input.status() != 1) {
            throw new ServiceException("状态仅支持 0=停用 1=启用（当前 " + input.status() + "）——"
                    + "请改为两者之一（正确写法：0=停用、1=启用）", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.status", input.status());
        }
        int modelType = input.modelTypeOrDefault();
        if (!LlmConfigInput.MODEL_TYPES.contains(modelType)) {
            throw new ServiceException("模型类型仅支持 1=生成模型、2=Embedding 模型、3=视觉模型，当前 " + input.modelType() // no-cjk-keep: zh user-facing message pending locale-key migration
                    + "——请改为三者之一，可在「大模型配置」页（/llm-configs）「模型类型」下拉选择", // no-cjk-keep: zh user-facing message pending locale-key migration
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.model_type", input.modelType());
        }
        if (modelType == LlmConfigInput.TYPE_EMBEDDING) {
            if (input.embeddingDimension() == null) {
                throw new ServiceException("embedding 模型必须填写向量维度（embedding_dimension）——"
                        + "请在「向量维度」补填 1~16000 的整数，且与知识库向量表维度一致",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.embedding_dim_missing");
            }
            if (input.embeddingDimension() < LlmConfigInput.EMBEDDING_DIM_MIN
                    || input.embeddingDimension() > LlmConfigInput.EMBEDDING_DIM_MAX) {
                throw new ServiceException("向量维度须为 " + LlmConfigInput.EMBEDDING_DIM_MIN + "~"
                        + LlmConfigInput.EMBEDDING_DIM_MAX + " 之间的整数，当前 "
                        + input.embeddingDimension()
                        + "——请把「向量维度」改为该区间内的整数后重新保存", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.embedding_dim_range", LlmConfigInput.EMBEDDING_DIM_MIN, LlmConfigInput.EMBEDDING_DIM_MAX, input.embeddingDimension());
            }
            if (input.baseUrl() == null || input.baseUrl().isBlank()) {
                throw new ServiceException("embedding 模型必须填写 OpenAI 兼容端点基址（base_url）——"
                        + "请在「端点地址」补填基址（正确写法：https://api.deepseek.com/v1）",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.embedding_base_url");
            }
        }
        if (input.promptLimitTokens() != null && (input.promptLimitTokens()
                < LlmConfigInput.PROMPT_LIMIT_MIN || input.promptLimitTokens()
                > LlmConfigInput.PROMPT_LIMIT_MAX)) {
            throw new ServiceException("提示词上限须为 " + LlmConfigInput.PROMPT_LIMIT_MIN + "~"
                    + LlmConfigInput.PROMPT_LIMIT_MAX + " 之间的整数（token），当前 "
                    + input.promptLimitTokens()
                    + "——请把「提示词上限」改为该区间内的整数；留空则用默认 1048576",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.prompt_limit", LlmConfigInput.PROMPT_LIMIT_MIN, LlmConfigInput.PROMPT_LIMIT_MAX, input.promptLimitTokens());
        }
        if (input.isDefault() != 0 && input.isDefault() != 1) {
            throw new ServiceException("默认标记仅支持 0/1（当前 " + input.isDefault() + "）——"
                    + "请改为两者之一（正确写法：0=非默认、1=设为默认）", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.is_default", input.isDefault());
        }
        if (input.baseUrl() != null && input.baseUrl().length() > 500) {
            throw new ServiceException("端点地址过长（≤500 字，当前 " + input.baseUrl().length() + " 字）——"
                    + "请把「端点地址」缩短到 500 字以内后重新保存", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.base_url_too_long", input.baseUrl().length());
        }
        if (input.description() != null && input.description().length() > 500) {
            throw new ServiceException("说明过长（≤500 字，当前 " + input.description().length() + " 字）——"
                    + "请把「说明」缩短到 500 字以内后重新保存", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.description_too_long", input.description().length());
        }
        String family = input.tokenizerFamily();
        if (family != null && !family.isBlank()
                && !LlmConfigInput.TOKENIZER_FAMILIES.contains(family.trim())) {
            throw new ServiceException("token 预估引擎族仅支持 "
                    + String.join("/", LlmConfigInput.TOKENIZER_FAMILIES) + "（auto=按模型名自动匹配），当前 "
                    + family
                    + "——请改为清单内取值之一后重新保存（正确写法：auto）", BizErrorCode.VALIDATION_ERROR).withMessageKey("llmconfig.validate.tokenizer_family", String.join("/", LlmConfigInput.TOKENIZER_FAMILIES), family);
        }
    }

 
    private void clearDefaultInDomain(int modelType) {
        jdbcTemplate.update("UPDATE tp_llm_config SET is_default = 0 WHERE is_default = 1 AND model_type = ?",
                modelType);
    }

    private LlmConfigInfo mapInfo(ResultSet rs, int rowNum) throws SQLException {
        return new LlmConfigInfo(
                rs.getLong("id"), rs.getString("name"), rs.getString("provider"),
                rs.getString("model_name"),
                rs.getString("api_key") == null ? null : ConfigCipher.MASK,
                rs.getString("base_url"), rs.getInt("status"), rs.getInt("is_default"),
                rs.getString("description"), rs.getInt("prompt_limit_tokens"),
                rs.getString("tokenizer_family"), rs.getInt("model_type"),
                (Integer) rs.getObject("embedding_dimension"));
    }
}
