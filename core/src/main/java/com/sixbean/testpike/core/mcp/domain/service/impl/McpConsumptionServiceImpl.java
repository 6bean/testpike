package com.sixbean.testpike.core.mcp.domain.service.impl;

import com.sixbean.testpike.core.common.domain.component.DigestHex;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import com.sixbean.testpike.core.mcp.api.dto.McpAssemblyServer;
import com.sixbean.testpike.core.mcp.api.dto.McpInvocationInput;
import com.sixbean.testpike.core.mcp.domain.component.McpCallRefusals;
import com.sixbean.testpike.core.mcp.domain.component.McpToolSnapshot;
import com.sixbean.testpike.core.mcp.domain.component.ProjectMcpAuthView;
import com.sixbean.testpike.core.mcp.domain.service.McpConsumptionService;
import com.sixbean.testpike.core.mcp.infrastructure.dataobject.McpServerRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;


@Service
public class McpConsumptionServiceImpl implements McpConsumptionService {

    private static final Logger log = LoggerFactory.getLogger(McpConsumptionServiceImpl.class);

 
    private static final Set<String> CALLERS = Set.of("mcp", "ai", "user");
 
    private static final int TOOL_NAME_MAX = 100;
 
    private static final int ERROR_MAX = 500;

    private final NamedParameterJdbcTemplate named;
    private final ConfigCipher configCipher;

    public McpConsumptionServiceImpl(NamedParameterJdbcTemplate named, ConfigCipher configCipher) {
        this.named = named;
        this.configCipher = configCipher;
    }

    @Override
    public List<McpAssemblyServer> getAssemblyServers() {
        return queryAssemblyServers();
    }

    @Override
    public List<McpAssemblyServer> getAssemblyServers(Long projectId) {
        if (projectId == null) {
            return queryAssemblyServers();
        }
        List<McpAssemblyServer> all = queryAssemblyServers();
        ProjectMcpAuthView config;
        try {
            config = loadProjectAuth(projectId);
        } catch (Exception e) {
            log.warn("project MCP inheritance config read raised, falling back to global assembly (project_id={}): {}", projectId, e.toString());
            return all;
        }
        if (config == null) {
            return all;
        }
        if (config.enabled() == 0) {
            return List.of();
        }
        List<String> templateTools = McpToolSnapshot.stringList(config.templateToolsJson());
        if (templateTools.isEmpty()) {
            log.warn("project {} inherited template (id={}) carries an empty or malformed tool list, falling back to global assembly",
                    projectId, config.templateId());
            return all;
        }
        Set<String> allow = new java.util.HashSet<>(templateTools);
        return all.stream()
                .map(s -> new McpAssemblyServer(s.serverId(), s.name(), s.endpoint(),
                        s.transport(), s.auth(),
                        s.toolNames().stream().filter(allow::contains).toList()))
                .toList();
    }

    
    private ProjectMcpAuthView loadProjectAuth(Long projectId) {
        List<ProjectMcpAuthView> rows = named.query("""
                SELECT a.template_id, a.enabled, t.tools::text AS template_tools_json
                FROM tp_project_mcp_auth a
                LEFT JOIN tp_mcp_auth_template t ON t.id = a.template_id
                WHERE a.project_id = :projectId
                """, new MapSqlParameterSource("projectId", projectId),
                (rs, i) -> new ProjectMcpAuthView(rs.getLong("template_id"), rs.getInt("enabled"),
                        rs.getString("template_tools_json")));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<McpAssemblyServer> queryAssemblyServers() {
        List<McpServerRow> rows = named.query(
                "SELECT m.id, m.name, m.endpoint, m.transport, m.auth_enc, m.tools_json::text AS tools_json"
                        + " FROM tp_mcp_server m WHERE m.enabled = 1 ORDER BY m.id ASC",
                new MapSqlParameterSource(),
                new BeanPropertyRowMapper<>(McpServerRow.class));
        return rows.stream()
                .map(r -> new McpAssemblyServer(r.getId(), r.getName(), r.getEndpoint(),
                        r.getTransport() == null ? 0 : r.getTransport(),
                        decryptAuth(r.getAuthEnc()),
                        enabledToolNames(r.getToolsJson())))
                .toList();
    }

    @Override
    public int recordInvocations(List<McpInvocationInput> invocations) {
        if (invocations == null || invocations.isEmpty()) {
            return 0;
        }
        for (McpInvocationInput inv : invocations) {
            validateShape(inv);
        }
        int written = 0;
        for (McpInvocationInput inv : invocations) {
            written += named.update("""
                    INSERT INTO tp_tool_invocation (caller, actor_id, task_id, tool_id, server_id,
                                                   tool_name, success, duration_ms, error, digest_hash,
                                                   masked, api_token_id)
                    VALUES (:caller, :actorId, :taskId, :toolId, :serverId,
                            :toolName, :success, :durationMs, :error, :digestHash,
                            :masked, :apiTokenId)
                    """, new MapSqlParameterSource()
                    .addValue("caller", inv.caller().trim())
                    .addValue("actorId", inv.actorId())
                    .addValue("taskId", inv.taskId())
                    .addValue("toolId", inv.toolId())
                    .addValue("serverId", inv.serverId())
                    .addValue("toolName", inv.toolName().trim())
                    .addValue("success", inv.success())
                    .addValue("durationMs", inv.durationMs())
                    .addValue("error", clip(inv.error()))
                    .addValue("digestHash", inv.digest() == null ? null : DigestHex.sha256(inv.digest()))
                    .addValue("masked", inv.masked())
                    .addValue("apiTokenId", inv.apiTokenId()));
        }
        return written;
    }

    
    private void validateShape(McpInvocationInput inv) {
        if (inv == null) {
            throw McpCallRefusals.recordBlank();
        }
        if (inv.caller() == null || !CALLERS.contains(inv.caller().trim())) {
            throw McpCallRefusals.callerIllegal(inv.caller());
        }
        if (inv.success() == null || (inv.success() != 0 && inv.success() != 1)) {
            throw McpCallRefusals.successFlagIllegal(inv.success());
        }
        if (inv.toolName() == null || inv.toolName().isBlank()) {
            throw McpCallRefusals.toolNameMissing();
        }
        if (inv.toolName().trim().length() > TOOL_NAME_MAX) {
            throw McpCallRefusals.toolNameTooLong(TOOL_NAME_MAX, inv.toolName().trim().length());
        }
        if (inv.serverId() == null && inv.toolId() == null
                && !"mcp".equals(inv.caller() == null ? null : inv.caller().trim())) {
            throw McpCallRefusals.dimensionMissing();
        }
    }

    
    private String decryptAuth(String authEnc) {
        if (authEnc == null || authEnc.isBlank()) {
            return null;
        }
        return configCipher.decrypt(authEnc);
    }

 
    private List<String> enabledToolNames(String toolsJson) {
        return McpToolSnapshot.enabledNames(toolsJson);
    }

 
    private static String clip(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= ERROR_MAX ? text : text.substring(0, ERROR_MAX);
    }
}
