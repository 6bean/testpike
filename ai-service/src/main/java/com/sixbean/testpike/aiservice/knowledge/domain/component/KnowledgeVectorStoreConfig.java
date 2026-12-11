package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.llm.domain.component.EmbeddingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgDistanceType;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgIndexType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;


@Configuration
public class KnowledgeVectorStoreConfig {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeVectorStoreConfig.class);

    
    public static final String SCHEMA_NAME = "knowledge";
    public static final String TABLE_NAME = "tp_knowledge_chunk";

    @Bean
    public PgVectorStore knowledgeVectorStore(JdbcTemplate jdbcTemplate,
                                              EmbeddingModel embeddingModel,
                                              EmbeddingProperties embeddingProperties) {
        int dimension = embeddingProperties.getDimension();
        assertEmbeddingColumnDimension(jdbcTemplate, SCHEMA_NAME, TABLE_NAME, dimension);
        log.info("knowledge vector store assembled schema={} table={} dimension={}",
                SCHEMA_NAME, TABLE_NAME, dimension);
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .schemaName(SCHEMA_NAME)
                .vectorTableName(TABLE_NAME)
                .idType(PgVectorStore.PgIdType.UUID)
                .dimensions(dimension)
                .distanceType(PgDistanceType.COSINE_DISTANCE)
                .indexType(PgIndexType.HNSW)
                .initializeSchema(false)
                .vectorTableValidationsEnabled(true)
                .build();
    }

    
    static void assertEmbeddingColumnDimension(JdbcTemplate jdbcTemplate,
                                               String schemaName, String tableName,
                                               int expectedDimension) {
        Integer actual = null;
        try {
            actual = jdbcTemplate.queryForObject(
                    "select atttypmod from pg_attribute"
                            + " where attrelid = cast(? as regclass) and attname = 'embedding'",
                    Integer.class, schemaName + "." + tableName);
        } catch (org.springframework.dao.DataAccessException e) {
            throw new IllegalStateException(
                    "Knowledge vector table is missing: " + schemaName + "." + tableName
                            + "; apply db/migration/V64__knowledge_vector_base.sql first", e);
        }
        if (actual == null || actual != expectedDimension) {
            throw new IllegalStateException(
                    "The configured embedding dimension does not match the vector table column:"
                            + " expected " + expectedDimension + " (llm.embedding.dimension),"
                            + " actual vector(" + actual + ") on " + schemaName + "."
                            + tableName + ". The rebuild endpoint is unreachable while startup"
                            + " is blocked, so repair on disk: run `python3 scripts/chain_slot.py"
                            + " align-vector --database <db> --dimension " + expectedDimension + "`"
                            + " (db name = path segment of the jdbc url). It switches an empty"
                            + " vector table in place; when vectors exist it reports their count"
                            + " and refuses, because old vectors must go through the full rebuild"
                            + " + re-ingest ledger (vectors are regenerable from source data)."
                            + " Then re-run the ingest pipeline.");
        }
    }
}
