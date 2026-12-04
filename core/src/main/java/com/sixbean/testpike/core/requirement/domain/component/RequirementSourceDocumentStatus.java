package com.sixbean.testpike.core.requirement.domain.component;

import com.sixbean.testpike.core.requirement.api.dto.RequirementInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Derives, for a page of requirement points, whether the document named by
 * their evidence anchor still exists.
 *
 * <p>Three states, mirroring the orphan-anchor ledger byte for byte
 * ({@code tools/requirement_anchor_orphan_gate.py}): a point without an
 * anchor document id answers {@code null} (hand-written point, nothing to
 * check); an anchored point whose document row is gone answers {@code true};
 * an anchor that still resolves answers {@code false}. The flag is never
 * guessed from the anchor text alone - only the document table can answer it.
 *
 * <p>Unknown is not folded into either family: if the document lookup itself
 * fails, the flags stay {@code null} and a warning names the exception type,
 * so a broken probe can never be reported as "document exists" or "document
 * deleted" (a wrong family on screen is worse than an absent one).
 */
@Component
public class RequirementSourceDocumentStatus {

    private static final Logger LOG = LoggerFactory.getLogger(RequirementSourceDocumentStatus.class);

    private final JdbcTemplate jdbcTemplate;

    public RequirementSourceDocumentStatus(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Fills the flag on every row of {@code rows}; one extra round trip total. */
    public List<RequirementInfo> decorate(List<RequirementInfo> rows) {
        if (rows == null || rows.isEmpty()) {
            return rows == null ? List.of() : rows;
        }
        Set<Long> cited = new LinkedHashSet<>();
        for (RequirementInfo row : rows) {
            Long documentId = anchorDocumentId(row);
            if (documentId != null) {
                cited.add(documentId);
            }
        }
        Set<Long> existing = cited.isEmpty() ? Set.of() : existingDocumentIds(cited);
        boolean known = !cited.isEmpty() && existing != null;
        List<RequirementInfo> decorated = new ArrayList<>(rows.size());
        for (RequirementInfo row : rows) {
            Long documentId = anchorDocumentId(row);
            Boolean missing = !known || documentId == null ? null : !existing.contains(documentId);
            decorated.add(new RequirementInfo(row.id(), row.projectId(), row.source(),
                    row.sourceId(), row.title(), row.acceptanceCriteria(), row.status(),
                    row.chapter(), row.createdBy(), row.createdAt(), row.updatedAt(),
                    row.version(), row.sourceAnchor(), row.fingerprint(), missing));
        }
        return decorated;
    }

    private static Long anchorDocumentId(RequirementInfo row) {
        return row.sourceAnchor() == null ? null : row.sourceAnchor().documentId();
    }

    /** Answers null when the probe failed (unknown), never an empty set that
     *  would read as "all documents are gone". */
    private Set<Long> existingDocumentIds(Set<Long> ids) {
        List<Long> ordered = new ArrayList<>(ids);
        StringBuilder sql = new StringBuilder("SELECT id FROM tp_document WHERE id IN (");
        for (int i = 0; i < ordered.size(); i++) {
            sql.append(i == 0 ? "?" : ",?");
        }
        sql.append(')');
        try {
            return new HashSet<>(jdbcTemplate.queryForList(sql.toString(), Long.class,
                    ordered.toArray()));
        } catch (DataAccessException ex) {
            LOG.warn("source-document existence probe failed ({}); leaving the flag unknown",
                    ex.getClass().getSimpleName());
            return null;
        }
    }
}
