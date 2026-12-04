package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.core.linkage.api.dto.UpstreamOwnership;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

/**
 * Single source for "which project and creator own an upstream object".
 * The impact ledger deliberately stores no project column (one ledger, one
 * truth), so every consumer — the panel read and the urge scan — resolves
 * ownership by reading the object row itself through this component. A new
 * bus member becomes resolvable here together with its edge rows, never by
 * trusting a caller-supplied project id.
 * <p>The physical table of every kind comes from
 * {@link LinkageObjectTables} (the bus-token binding the orphan-edge scan
 * also reads); this class only adds the per-kind column shape. The old
 * private two-row table drifted from that binding and left 117 pending
 * impact rows (doc / api_spec / mock / perf_scenario) permanently
 * unresolvable — two tables of one fact drift the moment one side grows.
 * <p>Column-shape facts, verified against the live schema:
 * <ul>
 * <li>case / requirement carry {@code title}; doc / api_spec carry the same
 * label under {@code name};</li>
 * <li>tp_mock_stub keeps no project or creator column — its project is the
 * owning mock space's, resolved with one join; absence of a creator stays
 * honest (null) instead of being invented;</li>
 * <li>tp_perf_scenario carries a project but no creator column.</li>
 * </ul>
 */
@Component
public class LinkageUpstreamOwnership {

    private static final Logger log = LoggerFactory.getLogger(LinkageUpstreamOwnership.class);

    /**
     * Column shape for one bus member. {@code creatorColumn}/{@code titleColumn}
     * may be null when the table really keeps no such column; {@code hopTable}
     * resolves the project through one join (mock -> mock space).
     */
    private record Columns(String titleColumn, String creatorColumn, String projectColumn,
                           String hopTable, String hopLocalColumn, String hopKeyColumn) {

        Columns(String titleColumn, String creatorColumn, String projectColumn) {
            this(titleColumn, creatorColumn, projectColumn, null, null, null);
        }
    }

    /** kind -> column shape; the table itself comes from LinkageObjectTables. */
    private static final Map<String, Columns> OWNERSHIP = Map.of(
            "case", new Columns("title", "created_by", "project_id"),
            "requirement", new Columns("title", "created_by", "project_id"),
            "doc", new Columns("name", "created_by", "project_id"),
            "api_spec", new Columns("name", "created_by", "project_id"),
            "mock", new Columns("name", null, "project_id",
                    "tp_mock_space", "space_id", "id"),
            "perf_scenario", new Columns("name", null, "project_id"));

    private final NamedParameterJdbcTemplate named;

    public LinkageUpstreamOwnership(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /** True when this bus member has a registered ownership path. */
    public boolean knows(String kind) {
        return kind != null && OWNERSHIP.containsKey(kind) && LinkageObjectTables.isBound(kind);
    }

    /** Human label used inside notification copy (raw token as honest fallback). */
    public static String labelOf(String kind) {
        return switch (kind == null ? "" : kind) {
            case "case" -> "用例";
            case "requirement" -> "需求";
            case "doc" -> "文档";
            case "api_spec" -> "接口契约";
            case "mock" -> "Mock桩";
            case "perf_scenario" -> "性能场景";
            default -> kind;
        };
    }

    /** Resolve project + creator + title of the upstream row; empty when unknown kind or deleted row. */
    public Optional<UpstreamOwnership> resolve(String kind, long upstreamId) {
        Columns columns = kind == null ? null : OWNERSHIP.get(kind);
        if (columns == null || !LinkageObjectTables.isBound(kind)) {
            return Optional.empty();
        }
        String table = LinkageObjectTables.tableOf(kind).orElse(null);
        if (table == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(named.queryForObject(
                    selectSql(table, columns),
                    new MapSqlParameterSource("upstreamId", upstreamId),
                    (rs, n) -> new UpstreamOwnership(
                            rs.getLong("project_id"),
                            rs.getObject("created_by", Long.class),
                            rs.getString("title"))));
        } catch (org.springframework.dao.EmptyResultDataAccessException gone) {
            return Optional.empty();
        } catch (org.springframework.dao.DataAccessException broken) {
            // e.g. an orphan stub whose owning space row was deleted: the
            // project is genuinely unresolvable, not a crash cause. The
            // reason stays visible (R53) because a broken column shape is
            // a registration bug, not steady state.
            log.warn("linkage upstream ownership lookup failed for kind={} id={}: {}",
                    kind, upstreamId, broken.getMessage());
            return Optional.empty();
        }
    }

    private static String selectSql(String table, Columns c) {
        // a bare NULL literal is "unknown" typed in PostgreSQL and the JDBC
        // Long conversion rejects it; the cast keeps the column typed bigint
        String creator = c.creatorColumn() == null ? "CAST(NULL AS bigint)" : c.creatorColumn();
        String title = c.titleColumn() == null ? "NULL" : c.titleColumn();
        if (c.hopTable() == null) {
            return "SELECT " + c.projectColumn() + " AS project_id, " + creator
                    + " AS created_by, " + title + " AS title FROM " + table
                    + " WHERE id = :upstreamId";
        }
        return "SELECT h." + c.projectColumn() + " AS project_id, " + creator
                + " AS created_by, m." + c.titleColumn() + " AS title FROM " + table
                + " m JOIN " + c.hopTable() + " h ON h." + c.hopKeyColumn()
                + " = m." + c.hopLocalColumn() + " WHERE m.id = :upstreamId";
    }
}
