package com.sixbean.testpike.aiservice.knowledge.domain.component;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Single source for knowledge-ledger lookups: the ledger table
 * (tp_knowledge_doc) owns the mapping between a ledger entry id — the value
 * every ingested vector carries in its {@code doc_id} metadata — and the
 * source object that produced it ({@code source_ref}, e.g. a tp_document id).
 * <p>Any consumer that received a retrieval hit and needs the originating
 * document id must resolve it here rather than guessing an identity between
 * the two id spaces: a document's ledger id and its tp_document id are
 * unrelated numbers, and code that assumes they coincide silently drops
 * every hit (the failure shape this component exists to prevent).
 */
@Component
public class KnowledgeLedgerLocator {

    private final NamedParameterJdbcTemplate jdbc;

    public KnowledgeLedgerLocator(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The ACTIVE ledger row that ingested the given source object for this
     * project, or null when the object was never indexed (or was retired).
     */
    public Long activeId(String sourceType, long projectId, long sourceRef) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM tp_knowledge_doc WHERE source_type = :sourceType"
                        + " AND project_id = :projectId AND source_ref = :sourceRef"
                        + " AND status = '" + KnowledgeMetadataFields.ACTIVE + "'",
                new MapSqlParameterSource()
                        .addValue("sourceType", sourceType)
                        .addValue("projectId", projectId)
                        .addValue("sourceRef", sourceRef),
                Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /**
     * Reverse of {@link #activeId}: the document a ledger row was ingested
     * from, resolved only for an ACTIVE test-spec ledger. Retrieval hits
     * carry the ledger id, and booking doors speak the document id space;
     * a ledger that was retired or never backed by a document answers null
     * so the caller drops the hit instead of guessing an identity.
     */
    public Long documentRefForLedger(long ledgerId) {
        List<Long> refs = jdbc.queryForList(
                "SELECT source_ref FROM tp_knowledge_doc WHERE id = :ledgerId"
                        + " AND source_type = '" + KnowledgeMetadataFields.SOURCE_TYPE_TEST_SPEC + "'"
                        + " AND status = '" + KnowledgeMetadataFields.ACTIVE + "'",
                new MapSqlParameterSource("ledgerId", ledgerId),
                Long.class);
        return refs.isEmpty() ? null : refs.get(0);
    }
}
