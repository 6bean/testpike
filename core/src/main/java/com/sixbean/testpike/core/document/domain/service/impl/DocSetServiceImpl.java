package com.sixbean.testpike.core.document.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import com.sixbean.testpike.core.document.domain.service.DocSetService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Persistence face of the document-set grouping facade. All guards (name
 * shape, project scoping, idempotent membership writes) live here so every
 * facade — admin bridge, internal endpoint, MCP upload tool — shares one
 * verdict source instead of re-checking in its own layer.
 */
@Service
public class DocSetServiceImpl implements DocSetService {

    private static final int NAME_MAX = 255;
    private static final int NOTE_MAX = 1000;
    private static final int PAGE_SIZE_MAX = 200;

    // User-visible default bundle name. Registered business seed data (zh-first
    // locale for entity names), NOT UI chrome: the set row is editable data,
    // identical to the value seeded by migration V734 so legacy backfill and
    // lazy creation converge on one row per project.
    private static final String DEFAULT_SET_NAME = "默认文档集"; // no-cjk-keep: business seed data (entity name value, zh-first), same source as V734 seed

    private static final String SET_COLUMNS = """
            SELECT s.id, s.project_id, s.name, s.note,
                   (SELECT count(*) FROM tp_document d WHERE d.set_id = s.id) AS document_count,
                   s.created_at, s.updated_at,
                   (SELECT count(*) FROM tp_document d WHERE d.set_id = s.id AND d.status = 4) AS extracted_count,
                   (SELECT count(*) FROM tp_document d WHERE d.set_id = s.id AND d.status = 3) AS extracting_count
            FROM tp_doc_set s
            """;

    private static final RowMapper<DocSetInfo> MAPPER = (rs, rowNum) -> new DocSetInfo(
            rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
            rs.getInt(5), rs.getObject(6, LocalDateTime.class),
            rs.getObject(7, LocalDateTime.class), rs.getInt(8), rs.getInt(9));

    private final NamedParameterJdbcTemplate named;

    public DocSetServiceImpl(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    @Override
    public DocSetInfo create(long projectId, String name, String note) {
        String trimmed = requireNameShape(name);
        String cleanNote = requireNoteShape(note);
        Long id = named.queryForObject(
                "INSERT INTO tp_doc_set (project_id, name, note) VALUES (:projectId, :name, :note) "
                        + "RETURNING id",
                new MapSqlParameterSource()
                        .addValue("projectId", projectId)
                        .addValue("name", trimmed)
                        .addValue("note", cleanNote),
                Long.class);
        return loadById(id);
    }

    @Override
    public DocSetInfo get(long id) {
        List<DocSetInfo> rows = named.query(SET_COLUMNS + " WHERE s.id = :id",
                new MapSqlParameterSource("id", id), MAPPER);
        if (rows.isEmpty()) {
            throw new ServiceException("文档集 #" + id + " 不存在，请刷新「文档管理」页的文档集列表后重试") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.get_not_found", id);
        }
        return rows.get(0);
    }

    @Override
    public PageResult<DocSetInfo> list(long projectId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), PAGE_SIZE_MAX);
        MapSqlParameterSource params = new MapSqlParameterSource("projectId", projectId);
        Long total = named.queryForObject(
                "SELECT count(*) FROM tp_doc_set WHERE project_id = :projectId", params, Long.class);
        List<DocSetInfo> rows = named.query(
                SET_COLUMNS + " WHERE s.project_id = :projectId ORDER BY s.id LIMIT :limit OFFSET :offset",
                params.addValue("limit", safeSize)
                        .addValue("offset", (long) (safePage - 1) * safeSize),
                MAPPER);
        return new PageResult<>(rows, total == null ? 0 : total);
    }

    @Override
    public DocSetInfo rename(long id, String name, String note) {
        String trimmed = requireNameShape(name);
        String cleanNote = requireNoteShape(note);
        int updated = named.update(
                "UPDATE tp_doc_set SET name = :name, note = :note, updated_at = now() WHERE id = :id",
                new MapSqlParameterSource()
                        .addValue("name", trimmed)
                        .addValue("note", cleanNote)
                        .addValue("id", id));
        if (updated == 0) {
            throw new ServiceException("文档集 #" + id + " 已不存在，请刷新「文档管理」页的文档集列表后重试") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.update_gone", id);
        }
        return loadById(id);
    }

    @Override
    public void delete(long id) {
        int deleted = named.update("DELETE FROM tp_doc_set WHERE id = :id",
                new MapSqlParameterSource("id", id));
        if (deleted == 0) {
            throw new ServiceException("文档集 #" + id + " 已不存在，请刷新「文档管理」页的文档集列表后重试") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.delete_gone", id);
        }
    }

    @Override
    public int assign(long setId, List<Long> documentIds) {
        LinkedHashSet<Long> ids = cleanIds(documentIds);
        long setProject = requireSetProject(setId,
                "目标文档集 #" + setId + " 不存在，请在「文档管理」页刷新后选择已有文档集，或先新建文档集");
        if (ids.isEmpty()) {
            throw new ServiceException("归入操作没有选中任何文档，请在「文档管理」列表勾选要归入的文档后再操作") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.assign_empty");
        }
        MapSqlParameterSource probe = new MapSqlParameterSource("ids", ids);
        List<Map<String, Object>> found = named.queryForList(
                "SELECT id, project_id FROM tp_document WHERE id IN (:ids)", probe);
        LinkedHashSet<Long> foundIds = new LinkedHashSet<>();
        for (Map<String, Object> row : found) {
            long documentId = ((Number) row.get("id")).longValue();
            foundIds.add(documentId);
            long docProject = ((Number) row.get("project_id")).longValue();
            if (docProject != setProject) {
                throw new ServiceException("文档 #" + documentId + " 属于项目 #" + docProject
                        + "，目标文档集属于项目 #" + setProject
                        + "，只有同项目的文档才能归入该文档集；请在顶栏切换到文档所属项目，"
                        + "或在「文档管理」页改选本项目的文档集后重试") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                     .withMessageKey("document.docset.assign_cross_project", documentId, docProject, setProject);
            }
        }
        List<Long> missing = ids.stream().filter(x -> !foundIds.contains(x)).toList();
        if (!missing.isEmpty()) {
            throw new ServiceException("文档 " + missing.stream().map(x -> "#" + x)
                    .collect(Collectors.joining("、")) + " 不存在，请刷新「文档管理」列表后重新勾选") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.docs_missing", missing.stream().map(x -> "#" + x).collect(Collectors.joining("、"))); // no-cjk-keep: separator literal carried verbatim from the existing fallback expression
        }
        // IS DISTINCT FROM keeps a replay of the same membership a true no-op:
        // unchanged rows never move updated_at (R28 sibling rule).
        return named.update(
                "UPDATE tp_document SET set_id = :setId, updated_at = now() "
                        + "WHERE id IN (:ids) AND set_id IS DISTINCT FROM :setId",
                probe.addValue("setId", setId));
    }

    @Override
    public List<Map<String, Object>> documents(long setId) {
        return named.queryForList(
                "SELECT d.id, d.name FROM tp_document d WHERE d.set_id = :setId ORDER BY d.id",
                new MapSqlParameterSource().addValue("setId", setId));
    }

    @Override
    public int unassign(long projectId, List<Long> documentIds) {
        LinkedHashSet<Long> ids = cleanIds(documentIds);
        if (ids.isEmpty()) {
            throw new ServiceException("移出操作没有选中任何文档，请在「文档管理」列表勾选要移出的文档后再操作") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.unassign_empty");
        }
        // Project scoping mirrors assign: the facade caller proves its verdict
        // over this project, so rows of any other project are refused naming
        // them, and an unknown id never passes through silently.
        MapSqlParameterSource probe = new MapSqlParameterSource("ids", ids);
        List<Map<String, Object>> found = named.queryForList(
                "SELECT id, project_id FROM tp_document WHERE id IN (:ids)", probe);
        LinkedHashSet<Long> foundIds = new LinkedHashSet<>();
        for (Map<String, Object> row : found) {
            long documentId = ((Number) row.get("id")).longValue();
            foundIds.add(documentId);
            long docProject = ((Number) row.get("project_id")).longValue();
            if (docProject != projectId) {
                throw new ServiceException("文档 #" + documentId + " 属于项目 #" + docProject
                        + "，本次操作的项目是 #" + projectId
                        + "，只有同项目的文档才能移出文档集；请在「顶栏」切换到文档所属项目后重试") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                     .withMessageKey("document.docset.unassign_cross_project", documentId, docProject, projectId);
            }
        }
        List<Long> missing = ids.stream().filter(x -> !foundIds.contains(x)).toList();
        if (!missing.isEmpty()) {
            throw new ServiceException("文档 " + missing.stream().map(x -> "#" + x)
                    .collect(Collectors.joining("、")) + " 不存在，请刷新「文档管理」列表后重新勾选") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.docs_missing", missing.stream().map(x -> "#" + x).collect(Collectors.joining("、"))); // no-cjk-keep: separator literal carried verbatim from the existing fallback expression
        }
        return named.update(
                "UPDATE tp_document SET set_id = NULL, updated_at = now() "
                        + "WHERE id IN (:ids) AND set_id IS NOT NULL",
                probe);
    }

    @Override
    public Long requireSetForUpload(long projectId, Long setId) {
        if (setId == null) {
            // An upload without an explicit bundle never lands outside all
            // attribution — it is routed into the project default set
            // (lazily created, same row the default-set backfill migrates),
            // so the ownership invariant holds for every facade without
            // rejecting callers.
            return ensureDefaultSetId(projectId);
        }
        long setProject = requireSetProject(setId,
                "指定的文档集 #" + setId + " 不存在，请刷新「文档管理」页重新选择，或留空按独立文档上传");
        if (setProject != projectId) {
            throw new ServiceException("文档集 #" + setId + " 属于项目 #" + setProject
                    + "，本次上传的目标项目是 #" + projectId
                    + "；请在「文档管理」页选择当前项目下的文档集，或留空按独立文档上传") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.upload_cross_project", setId, setProject, projectId);
        }
        return setId;
    }

    /**
     * Resolve-or-create the project default set (at most one per project,
     * guarded by the partial unique index on is_default). Concurrent first
     * uploads fold into a single row: the loser of the insert race reads back
     * the winner's id instead of surfacing a conflict to the user.
     */
    private Long ensureDefaultSetId(long projectId) {
        List<Long> existing = named.queryForList(
                "SELECT id FROM tp_doc_set WHERE project_id = :projectId AND is_default",
                new MapSqlParameterSource("projectId", projectId), Long.class);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        try {
            return named.queryForObject(
                    "INSERT INTO tp_doc_set (project_id, name, note, is_default) "
                            + "VALUES (:projectId, :name, :note, TRUE) RETURNING id",
                    new MapSqlParameterSource()
                            .addValue("projectId", projectId)
                            .addValue("name", DEFAULT_SET_NAME)
                            .addValue("note",
                                    "系统自动创建：收纳未显式分组的上传文档"), // no-cjk-keep: business seed data (entity note value, zh-first)
                    Long.class);
        } catch (DuplicateKeyException e) {
            return named.queryForObject(
                    "SELECT id FROM tp_doc_set WHERE project_id = :projectId AND is_default",
                    new MapSqlParameterSource("projectId", projectId), Long.class);
        }
    }

    private long requireSetProject(long setId, String missingMessage) {
        List<Long> projects = named.queryForList(
                "SELECT project_id FROM tp_doc_set WHERE id = :id",
                new MapSqlParameterSource("id", setId), Long.class);
        if (projects.isEmpty()) {
            throw new ServiceException(missingMessage);
        }
        return projects.get(0);
    }

    private DocSetInfo loadById(Long id) {
        List<DocSetInfo> rows = named.query(SET_COLUMNS + " WHERE s.id = :id",
                new MapSqlParameterSource("id", id), MAPPER);
        if (rows.isEmpty()) {
            throw new ServiceException("文档集 #" + id + " 写入后未能读回，"
                    + "请在「文档管理」页刷新文档集列表后重试；持续出现请联系管理员检查数据库") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.reload_missing", id);
        }
        return rows.get(0);
    }

    private static LinkedHashSet<Long> cleanIds(List<Long> documentIds) {
        if (documentIds == null) {
            return new LinkedHashSet<>();
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Long id : documentIds) {
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String requireNameShape(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new ServiceException("文档集名称不能为空，请在「文档管理」页的文档集表单里填写名称后再保存") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.name_empty");
        }
        if (trimmed.length() > NAME_MAX) {
            throw new ServiceException("文档集名称不能超过 " + NAME_MAX + " 字（当前 "
                    + trimmed.length() + " 字），请在「文档管理」页的文档集表单缩短名称后再保存") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.name_too_long", NAME_MAX, trimmed.length());
        }
        return trimmed;
    }

    private static String requireNoteShape(String note) {
        if (note == null) {
            return null;
        }
        String trimmed = note.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > NOTE_MAX) {
            throw new ServiceException("文档集说明不能超过 " + NOTE_MAX + " 字（当前 "
                    + trimmed.length() + " 字），请在「文档管理」页的文档集表单缩短说明后再保存") // no-cjk-keep: existing fallback sentence re-terminated mechanically to append the message key chain
                 .withMessageKey("document.docset.note_too_long", NOTE_MAX, trimmed.length());
        }
        return trimmed;
    }
}
