package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the document-set data model that the joint-extraction extension round
 * builds on: tp_doc_set carries the bundle identity inside a project and
 * tp_document.set_id is the nullable grouping key. The column shapes are
 * asserted from the live schema (not from an ORM model) because both the
 * first-install channel and the upgrade replay channel must land the same
 * structure, and this test runs against whichever channel produced the
 * current database.
 */
@SpringBootTest(classes = CoreApplication.class)
class DocSetSchemaTest {

    private static final Set<String> DOC_SET_COLUMNS = new HashSet<>(List.of(
            "id", "project_id", "name", "note", "created_at", "updated_at", "is_default"));

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void docSetTableCarriesTheBundleIdentityColumns() {
        List<String> columns = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_name = 'tp_doc_set'",
                String.class);
        assertEquals(DOC_SET_COLUMNS, new HashSet<>(columns),
                "tp_doc_set must expose exactly the bundle identity columns the grouping facade consumes");
    }

    @Test
    void documentSetIdIsNullableForeignKeyDetachingOnSetDelete() {
        Integer nullable = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.columns "
                        + "WHERE table_name = 'tp_document' AND column_name = 'set_id' "
                        + "AND is_nullable = 'YES'",
                Integer.class);
        assertEquals(1, nullable,
                "tp_document.set_id must exist and be nullable so every pre-existing document keeps the single-document path");

        String refTable = jdbcTemplate.queryForObject(
                "SELECT rt.relname FROM pg_constraint c "
                        + "JOIN pg_class r ON r.oid = c.conrelid "
                        + "JOIN pg_class rt ON rt.oid = c.confrelid "
                        + "WHERE r.relname = 'tp_document' AND c.contype = 'f' "
                        + "AND c.conkey @> ARRAY[(SELECT attnum FROM pg_attribute "
                        + "WHERE attrelid = c.conrelid AND attname = 'set_id')]::smallint[]",
                String.class);
        assertEquals("tp_doc_set", refTable, "set_id must reference the set table so joins stay indexable");

        String deleteRule = jdbcTemplate.queryForObject(
                "SELECT c.confdeltype FROM pg_constraint c "
                        + "JOIN pg_class r ON r.oid = c.conrelid "
                        + "WHERE r.relname = 'tp_document' AND c.contype = 'f' "
                        + "AND c.conkey @> ARRAY[(SELECT attnum FROM pg_attribute "
                        + "WHERE attrelid = c.conrelid AND attname = 'set_id')]::smallint[]",
                String.class);
        assertEquals("n", deleteRule,
                "deleting a set must detach its documents (SET NULL), never cascade into them");
    }

    @Test
    void stampedDocumentsRouteToSameProjectSetsAndDefaultStaysUnique() {
        Integer foreignStamps = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document d "
                        + "JOIN tp_doc_set s ON s.id = d.set_id "
                        + "WHERE s.project_id IS DISTINCT FROM d.project_id",
                Integer.class);
        assertEquals(0, foreignStamps,
                "V734 folds set-less documents into the per-project default set, so a stamped "
                        + "set_id is a legitimate shape but must always point to a set inside its own project");

        Integer duplicatedDefaults = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM (SELECT project_id FROM tp_doc_set WHERE is_default "
                        + "GROUP BY project_id HAVING count(*) > 1) dups",
                Integer.class);
        assertEquals(0, duplicatedDefaults,
                "the lazy resolve-or-create path and the migration backfill converge on a single "
                        + "default set per project (partial unique index is the storage guard)");
    }
}
