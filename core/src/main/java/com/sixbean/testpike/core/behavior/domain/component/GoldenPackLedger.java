package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackItemRow;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackSummary;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Golden annotation pack ledger .
 * A pack pins one project's in-scope requirements and cases into an
 * append-only versioned snapshot so a pipeline replay can be scored against
 * the exact annotation set behind its verdict instead of against a live table
 * that keeps moving. Inclusion reuses the live listing predicate
 * (deleted = 0 and the retired status excluded, same source as the
 * requirement gap listing) and title normalization reuses
 * {@link GoldenPipelineStatistics#normalize}, so the pack digest and the
 * scorer's matching can never drift into two different "same title" rules
 * (R40 single source). Building over a project with no in-scope entries is
 * refused: an empty pack would turn every later replay into a fake number.
 */
@Component
public class GoldenPackLedger {

    /** Bounded ledger window (same worst-scale clamp as the drift listing). */
    static final int MAX_PAGE_SIZE = 200;
    /** Pack name length cap, matching the column width. */
    static final int MAX_NAME_LENGTH = 120;

    public static final String KIND_REQUIREMENT = "requirement";
    public static final String KIND_CASE = "case";

    /** Every pack read shares this column list — a new column lands in one place. */
    private static final String PACK_COLUMNS = """
            id, project_id, pack_name, pack_version, snapshot_digest,
            requirement_total, case_total, material_document_total, note, created_at""";

    private final NamedParameterJdbcTemplate named;

    public GoldenPackLedger(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    /**
     * Pins the project's current in-scope entries as the next pack version.
     * Existing versions are never rewritten — rebuild only appends
     * {@code latest + 1}, keeping every historical replay comparable.
     */
    public GoldenPackSummary build(long projectId, String packName, String note) {
        if (projectId <= 0) {
            throw new ValidationException("项目标识无效，请在项目页面内发起金样入册，或先在顶栏选择项目")  // no-cjk-keep: user-facing fallback message
                    .withMessageKey("behavior.golden_pack.project_required");
        }
        String name = packName == null ? "" : packName.trim();
        if (name.isEmpty()) {
            throw new ValidationException("金样包名称不能为空，请填写一个便于辨认的包名（例如「核心流程金样」）")  // no-cjk-keep: user-facing fallback message
                    .withMessageKey("behavior.golden_pack.name_required");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new ValidationException("金样包名称过长（上限 " + MAX_NAME_LENGTH + " 字），请缩短后重试")  // no-cjk-keep: user-facing fallback message
                    .withMessageKey("behavior.golden_pack.name_too_long", MAX_NAME_LENGTH);
        }
        String safeNote = note == null ? null : note.trim();
        if (safeNote != null && safeNote.length() > 500) {
            safeNote = safeNote.substring(0, 500);
        }

        List<GoldenPackItemRow> items = new ArrayList<>();
        items.addAll(named.query(
                "SELECT id, title FROM tp_requirement "
                        + "WHERE project_id = :p AND deleted = 0 AND status <> 3 ORDER BY id",
                new MapSqlParameterSource("p", projectId),
                (rs, n) -> new GoldenPackItemRow(KIND_REQUIREMENT, rs.getLong("id"),
                        rs.getString("title"), GoldenPipelineStatistics.normalize(rs.getString("title")))));
        items.addAll(named.query(
                "SELECT id, title FROM tp_test_case "
                        + "WHERE project_id = :p AND deleted = 0 AND status <> 9 ORDER BY id",
                new MapSqlParameterSource("p", projectId),
                (rs, n) -> new GoldenPackItemRow(KIND_CASE, rs.getLong("id"),
                        rs.getString("title"), GoldenPipelineStatistics.normalize(rs.getString("title")))));
        if (items.isEmpty()) {
            throw new ValidationException("该项目下没有可入册的需求点或用例，金样包建立被拒绝；"
                    + "请先在「需求管理」导入需求点，或在「用例管理」生成用例后重试")  // no-cjk-keep: user-facing fallback message
                    .withMessageKey("behavior.golden_pack.no_entries");
        }
        int requirementTotal = (int) items.stream().filter(i -> KIND_REQUIREMENT.equals(i.entryKind())).count();
        int caseTotal = items.size() - requirementTotal;
        Integer documents = named.queryForObject(
                "SELECT count(*) FROM tp_document WHERE project_id = :p",
                new MapSqlParameterSource("p", projectId), Integer.class);

        int nextVersion = named.queryForObject(
                "SELECT coalesce(max(pack_version), 0) + 1 FROM tp_ai_golden_pack "
                        + "WHERE project_id = :p AND pack_name = :n",
                new MapSqlParameterSource("p", projectId).addValue("n", name), Integer.class);

        String digest = digest(items);
        Long packId = named.queryForObject(
                "INSERT INTO tp_ai_golden_pack (project_id, pack_name, pack_version, snapshot_digest, "
                        + "requirement_total, case_total, material_document_total, note) "
                        + "VALUES (:p, :n, :v, :d, :rq, :c, :m, :note) RETURNING id",
                new MapSqlParameterSource("p", projectId).addValue("n", name).addValue("v", nextVersion)
                        .addValue("d", digest).addValue("rq", requirementTotal).addValue("c", caseTotal)
                        .addValue("m", documents == null ? 0 : documents).addValue("note", safeNote),
                Long.class);

        MapSqlParameterSource[] rows = items.stream()
                .map(i -> new MapSqlParameterSource()
                        .addValue("packId", packId).addValue("kind", i.entryKind())
                        .addValue("sourceId", i.sourceId()).addValue("title", i.title())
                        .addValue("normalized", i.normalizedTitle()))
                .toArray(MapSqlParameterSource[]::new);
        named.batchUpdate("INSERT INTO tp_ai_golden_pack_item (pack_id, entry_kind, source_id, title, normalized_title) "
                + "VALUES (:packId, :kind, :sourceId, :title, :normalized)", rows);

        GoldenPackSummary landed = latest(projectId, name);
        if (landed == null) {
            throw new ValidationException("金样包写入后未能读回，请稍后在标注包列表确认，或联系管理员检查数据库")  // no-cjk-keep: user-facing fallback message
                    .withMessageKey("behavior.golden_pack.readback_missing");
        }
        return landed;
    }

    /** Newest version of one named pack, or null when the name was never built. */
    public GoldenPackSummary latest(long projectId, String packName) {
        List<GoldenPackSummary> rows = named.query(
                "SELECT " + PACK_COLUMNS + " FROM tp_ai_golden_pack "
                        + "WHERE project_id = :p AND pack_name = :n ORDER BY pack_version DESC LIMIT 1",
                new MapSqlParameterSource("p", projectId).addValue("n", packName),
                (rs, n) -> mapPack(rs, n));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** One page of packs for a project, newest-version-first inside each family. */
    public GoldenPackPageView packsPage(long projectId, String packName, int page, int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        MapSqlParameterSource params = new MapSqlParameterSource("p", projectId);
        String filter = "";
        if (packName != null && !packName.isBlank()) {
            filter = " AND pack_name = :n";
            params.addValue("n", packName.trim());
        }
        Long total = named.queryForObject(
                "SELECT count(*) FROM tp_ai_golden_pack WHERE project_id = :p" + filter, params, Long.class);
        List<GoldenPackSummary> rows = named.query(
                "SELECT " + PACK_COLUMNS + " FROM tp_ai_golden_pack WHERE project_id = :p" + filter
                        + " ORDER BY pack_name ASC, pack_version DESC LIMIT :lim OFFSET :off",
                params.addValue("lim", safeSize).addValue("off", (safePage - 1) * safeSize),
                (rs, n) -> mapPack(rs, n));
        return new GoldenPackPageView(rows, total == null ? 0L : total, safePage, safeSize);
    }

    /** Pinned entries of one pack version (the annotation set a replay is scored against). */
    public List<GoldenPackItemRow> items(long packId) {
        return named.query(
                "SELECT entry_kind, source_id, title, normalized_title FROM tp_ai_golden_pack_item "
                        + "WHERE pack_id = :id ORDER BY entry_kind ASC, source_id ASC",
                new MapSqlParameterSource("id", packId),
                (rs, n) -> new GoldenPackItemRow(rs.getString("entry_kind"), rs.getLong("source_id"),
                        rs.getString("title"), rs.getString("normalized_title")));
    }

    /**
     * sha256 over the sorted "kind|normalized-title" lines. Sorting the lines
     * (not relying on row order) keeps two builds over the same entry set on
     * the same digest regardless of table insertion order.
     */
    private static String digest(List<GoldenPackItemRow> items) {
        List<String> lines = items.stream()
                .map(i -> i.entryKind() + "|" + i.normalizedTitle())
                .sorted()
                .toList();
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available on the JDK", e);
        }
    }

    private static GoldenPackSummary mapPack(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        Timestamp created = rs.getTimestamp("created_at");
        return new GoldenPackSummary(
                rs.getLong("id"), rs.getLong("project_id"), rs.getString("pack_name"),
                rs.getInt("pack_version"), rs.getString("snapshot_digest"),
                rs.getInt("requirement_total"), rs.getInt("case_total"),
                rs.getInt("material_document_total"), rs.getString("note"),
                created == null ? null : created.toLocalDateTime());
    }
}
