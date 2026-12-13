package com.sixbean.testpike.core.mcp.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiEndpointSpec;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiEndpointCatalog;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiEndpointIntrospector;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityDetailView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityPageView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.api.dto.McpToolRuntimeDefinitionView;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeGate;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeResolution;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read face of the capability registry.
 *
 * <p>The registry is a one-to-one extension of the tool registry: it owns what a tool row
 * cannot express (grant scope, confirmation mode, page anchor, exposure state) and joins
 * {@code tp_tool} by {@code tool_id} for everything else. Endpoint, request schema and the
 * write class therefore have a single home — changing a route on the tool row moves this
 * face with it, and no second copy is left to drift.
 *
 * <p>Every discovery entry narrows by the token scope set the caller passes in.
 * An empty or null set addresses nothing: a token granted no capability scope
 * must see an empty registry rather than the whole one.
 */
@Service
public class McpCapabilityServiceImpl implements McpCapabilityService {

    /** Upper bound one page may grow to; larger requests are clamped, never refused. */
    private static final int MAX_PAGE_SIZE = 200;

    /** Upper bound the keyword search returns before callers should page instead. */
    private static final int SEARCH_LIMIT = 100;

    /** Tool status value marking a row published, hence reachable through this face. */
    private static final int TOOL_PUBLISHED = 3;

    private static final String FROM_CLAUSE = """
            FROM tp_mcp_capability c
            JOIN tp_tool t ON t.id = c.tool_id
            """;

    private static final String SELECT_COLUMNS = """
            SELECT c.id, c.capability_key,
                   t.exec_spec->>'method' AS method, t.exec_spec->>'url' AS path,
                   c.scope, c.rbac_domain, c.confirm_mode, c.idempotent_required,
                   c.page_anchor, c.title_zh, c.title_en, c.status, c.sort_no
            """ + FROM_CLAUSE;

    private static final String DETAIL_COLUMNS = """
            SELECT c.capability_key,
                   t.exec_spec->>'method' AS method, t.exec_spec->>'url' AS path,
                   t.input_schema::text AS request_schema,
                   c.scope, c.rbac_domain, c.confirm_mode, c.idempotent_required,
                   c.page_anchor, c.title_zh, c.title_en
            """ + FROM_CLAUSE;

    private static final String KEYWORD_PREDICATE = """
            AND (lower(c.capability_key) LIKE :keyword ESCAPE '#' \
            OR lower(c.title_zh) LIKE :keyword ESCAPE '#' \
            OR lower(c.title_en) LIKE :keyword ESCAPE '#' \
            OR lower(coalesce(t.exec_spec->>'url', '')) LIKE :keyword ESCAPE '#')
            """;

    private static final String ACTIVE_PREDICATE =
            "WHERE c.status = 'active' AND t.status = " + TOOL_PUBLISHED + " AND c.expose_status = 'exposed'";

    /** Runtime face: the wire text lives on the tool row; the registry only grants the scope. */
    private static final String RUNTIME_COLUMNS = """
            SELECT c.capability_key,
                   coalesce(nullif(t.description, ''), c.title_zh) AS description,
                   t.input_schema::text AS request_schema,
                   t.exec_spec->>'method' AS method, t.exec_spec->>'url' AS path,
                   c.scope, c.confirm_mode, c.idempotent_required
            """ + FROM_CLAUSE;

    /** Empty root a tool row may carry before its declared parameters are backfilled. */
    private static final String EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{},\"required\":[]}";

    private final NamedParameterJdbcTemplate named;

    private final ApiEndpointCatalog catalog;

    private final RowMapper<McpCapabilityView> row;

    private final RowMapper<McpCapabilityDetailView> detailRow;

    private final McpCapabilityInvokeGate invokeGate;

    public McpCapabilityServiceImpl(NamedParameterJdbcTemplate named, ApiEndpointCatalog catalog,
                                    McpCapabilityInvokeGate invokeGate) {
        this.named = named;
        this.catalog = catalog;
        this.invokeGate = invokeGate;
        this.row = (rs, index) -> {
            String method = rs.getString("method");
            String path = rs.getString("path");
            return new McpCapabilityView(
                    rs.getLong("id"),
                    rs.getString("capability_key"),
                    method,
                    path,
                    writeClass(method, path),
                    rs.getString("scope"),
                    rs.getString("rbac_domain"),
                    rs.getString("confirm_mode"),
                    rs.getBoolean("idempotent_required"),
                    rs.getString("page_anchor"),
                    rs.getString("title_zh"),
                    rs.getString("title_en"),
                    rs.getString("status"),
                    rs.getInt("sort_no"));
        };
        this.detailRow = (rs, index) -> {
            String method = rs.getString("method");
            String path = rs.getString("path");
            return new McpCapabilityDetailView(
                    rs.getString("capability_key"),
                    method,
                    path,
                    rs.getString("request_schema"),
                    writeClass(method, path),
                    rs.getString("scope"),
                    rs.getString("rbac_domain"),
                    rs.getString("confirm_mode"),
                    rs.getBoolean("idempotent_required"),
                    rs.getString("page_anchor"),
                    rs.getString("title_zh"),
                    rs.getString("title_en"));
        };
    }

    @Override
    public List<McpCapabilityView> listActive() {
        return named.query(SELECT_COLUMNS + ACTIVE_PREDICATE + " ORDER BY c.sort_no, c.capability_key", row);
    }

    @Override
    public Optional<McpCapabilityView> findByKey(String capabilityKey) {
        List<McpCapabilityView> rows = named.query(
                SELECT_COLUMNS + "WHERE c.capability_key = :capabilityKey",
                new MapSqlParameterSource("capabilityKey", capabilityKey), row);
        return rows.stream().findFirst();
    }

    @Override
    public McpCapabilityPageView pageActive(String domain, String keyword, int page, int pageSize,
                                           Collection<String> grantedScopes) {
        if (page < 1) {
            throw new ServiceException("Capability listing page must be 1 or greater, got " + page
                    + "; please request the first page with page=1");
        }
        if (pageSize < 1) {
            throw new ServiceException("Capability listing page size must be 1 or greater, got " + pageSize
                    + "; set pageSize between 1 and " + MAX_PAGE_SIZE + " (example: 20)");
        }
        int size = Math.min(pageSize, MAX_PAGE_SIZE);
        Set<String> scopes = cleanScopes(grantedScopes);
        if (scopes.isEmpty()) {
            return new McpCapabilityPageView(List.of(), 0L, page, size);
        }

        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = whereClause(domain, keyword, scopes, params);
        Long total = named.queryForObject("SELECT count(*) " + FROM_CLAUSE + where, params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", (long) (page - 1) * size);
        List<McpCapabilityView> rows = named.query(
                SELECT_COLUMNS + where + " ORDER BY c.sort_no, c.capability_key LIMIT :limit OFFSET :offset",
                params, row);
        return new McpCapabilityPageView(rows, total == null ? 0L : total, page, size);
    }

    @Override
    public List<McpCapabilityView> search(String keyword, Collection<String> grantedScopes) {
        Set<String> scopes = cleanScopes(grantedScopes);
        if (scopes.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = whereClause(null, keyword, scopes, params);
        params.addValue("limit", SEARCH_LIMIT);
        return named.query(
                SELECT_COLUMNS + where + " ORDER BY c.sort_no, c.capability_key LIMIT :limit", params, row);
    }

    @Override
    public Optional<McpCapabilityDetailView> describe(String capabilityKey, Collection<String> grantedScopes) {
        Set<String> scopes = cleanScopes(grantedScopes);
        if (capabilityKey == null || capabilityKey.isBlank() || scopes.isEmpty()) {
            return Optional.empty();
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("capabilityKey", capabilityKey)
                .addValue("grantedScopes", scopes);
        List<McpCapabilityDetailView> rows = named.query(
                DETAIL_COLUMNS + "WHERE c.capability_key = :capabilityKey AND c.status = 'active' "
                        + "AND c.expose_status = 'exposed' AND c.scope IN (:grantedScopes)",
                params, detailRow);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<McpCapabilityResolveView> resolve(String capabilityKey, Collection<String> grantedScopes,
                                                      Long callerProjectId) {
        if (capabilityKey == null || capabilityKey.isBlank()) {
            return Optional.empty();
        }
        // One row read feeds the gate: exposure needs the capability state, the bound tool state
        // and the exposure flag together, and the write class derives from the live request
        // mappings exactly as it does on the listing face.
        List<McpCapabilityInvokeResolution.Facts> rows = named.query(
                "SELECT c.capability_key, c.scope, c.status, c.expose_status, c.idempotent_required,"
                        + " t.status AS tool_status, t.project_id,"
                        + " t.exec_spec->>'method' AS method, t.exec_spec->>'url' AS path"
                        + " FROM tp_mcp_capability c JOIN tp_tool t ON t.id = c.tool_id"
                        + " WHERE c.capability_key = :capabilityKey",
                new MapSqlParameterSource("capabilityKey", capabilityKey),
                (rs, index) -> {
                    boolean exposed = "active".equals(rs.getString("status"))
                            && rs.getInt("tool_status") == TOOL_PUBLISHED
                            && "exposed".equals(rs.getString("expose_status"));
                    long projectValue = rs.getLong("project_id");
                    Long projectId = rs.wasNull() ? null : projectValue;
                    String method = rs.getString("method");
                    String path = rs.getString("path");
                    // The routing key of a read call derives from the bound tool row here and
                    // nowhere else: the channel that executes the read receives it, so no second
                    // copy of method and path ever needs to be composed downstream.
                    String endpointKey = method == null || path == null
                            ? null : ApiEndpointIntrospector.endpointKey(method, path);
                    return new McpCapabilityInvokeResolution.Facts(
                            rs.getString("capability_key"),
                            rs.getString("scope"),
                            exposed,
                            writeClass(method, path),
                            rs.getBoolean("idempotent_required"),
                            projectId,
                            endpointKey);
                });
        Collection<String> scopes = grantedScopes == null ? List.of() : grantedScopes;
        return rows.stream().findFirst()
                .map(facts -> McpCapabilityInvokeResolution.resolve(facts, invokeGate, scopes, callerProjectId));
    }

    @Override
    public List<McpToolRuntimeDefinitionView> listRuntimeDefinitions() {
        return named.query(RUNTIME_COLUMNS + ACTIVE_PREDICATE + " ORDER BY c.sort_no, c.capability_key",
                (rs, index) -> {
                    String schema = rs.getString("request_schema");
                    return new McpToolRuntimeDefinitionView(
                            rs.getString("capability_key"),
                            rs.getString("description"),
                            schema == null || schema.isBlank() ? EMPTY_SCHEMA : schema,
                            writeClass(rs.getString("method"), rs.getString("path")),
                            rs.getString("scope"),
                            rs.getString("confirm_mode"),
                            rs.getBoolean("idempotent_required"));
                });
    }

    /**
     * Whether the bound endpoint changes data, taken from the endpoint catalog: the catalog
     * derives the class from the live request mappings, so a locally kept set of write method
     * names would be a second classification to keep in step.
     *
     * <p>An endpoint the catalog does not know reports as a write: an unknown shape must never
     * be advertised as a safe read.
     */
    private boolean writeClass(String method, String path) {
        if (method == null || path == null) {
            return true;
        }
        ApiEndpointSpec spec = catalog.find(ApiEndpointIntrospector.endpointKey(method, path));
        return spec == null || spec.writeClass();
    }

    private String whereClause(String domain, String keyword, Set<String> scopes,
                               MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder(ACTIVE_PREDICATE + " AND c.scope IN (:grantedScopes)");
        params.addValue("grantedScopes", scopes);
        if (domain != null && !domain.isBlank()) {
            where.append(" AND c.rbac_domain = :domain");
            params.addValue("domain", domain.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(KEYWORD_PREDICATE);
            params.addValue("keyword", likePattern(keyword));
        }
        return where.toString();
    }

    private String likePattern(String keyword) {
        String escaped = keyword.trim().toLowerCase()
                .replace("#", "##")
                .replace("%", "#%")
                .replace("_", "#_");
        return "%" + escaped + "%";
    }

    private Set<String> cleanScopes(Collection<String> grantedScopes) {
        Set<String> scopes = new LinkedHashSet<>();
        if (grantedScopes != null) {
            for (String scope : grantedScopes) {
                if (scope != null && !scope.isBlank()) {
                    scopes.add(scope.trim());
                }
            }
        }
        return scopes;
    }
}
