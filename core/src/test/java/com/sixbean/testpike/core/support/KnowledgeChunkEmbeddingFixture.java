package com.sixbean.testpike.core.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Builds the embedding literal for knowledge.tp_knowledge_chunk fixtures from
 * the live column definition instead of a hard-coded width.
 *
 * The column shipped as vector(1536) and was later widened to vector(2048) by
 * an embedding-model migration. Fixtures that spelled out a 1536-length literal
 * then failed with "expected 2048 dimensions, not 1536" on every slot whose
 * schema had moved on, which is schema drift blindness, not product behavior.
 * Reading the pgvector width from pg_attribute keeps one source of truth for
 * all consumers and survives the next width change.
 */
public final class KnowledgeChunkEmbeddingFixture {

    private KnowledgeChunkEmbeddingFixture() {
    }

    /**
     * Live pgvector width of the chunk embedding column. pgvector stores the
     * declared dimension directly in atttypmod; -1 means an unconstrained
     * vector column, where any fixed small width is acceptable for fixtures.
     */
    public static int liveDimensions(JdbcTemplate jdbcTemplate) {
        Integer mod = jdbcTemplate.queryForObject(
                "SELECT a.atttypmod FROM pg_attribute a "
                        + "JOIN pg_class c ON c.oid = a.attrelid "
                        + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                        + "WHERE n.nspname = 'knowledge' "
                        + "AND c.relname = 'tp_knowledge_chunk' "
                        + "AND a.attname = 'embedding'",
                Integer.class);
        return (mod == null || mod <= 0) ? 1 : mod;
    }

    /** SQL expression producing a zero vector sized to the live column. */
    public static String zeroVectorSql(JdbcTemplate jdbcTemplate) {
        int dimensions = liveDimensions(jdbcTemplate);
        return "('[' || repeat('0,', " + (dimensions - 1) + ") || '0]')::vector";
    }
}
