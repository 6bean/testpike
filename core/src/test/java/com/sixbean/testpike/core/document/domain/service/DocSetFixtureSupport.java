package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Shared fixture support for the document-set test family (R40 single
 * source): bundle rows and member-document rows are booked through these
 * doors and swept by id after each test, so no test class re-declares the
 * same create/cleanup block. Adopt-and-sweep leaves the shipped baseline
 * untouched (R37) and stays honest when a test fails midway. Test-scoped
 * component (same wiring precedent as DocumentExtractionTestRig).
 */
@Component
final class DocSetFixtureSupport {

    private final DocSetService docSetService;
    private final JdbcTemplate jdbcTemplate;
    private final List<Long> createdSetIds = new ArrayList<>();
    private final List<Long> createdDocumentIds = new ArrayList<>();

    @Autowired
    DocSetFixtureSupport(DocSetService docSetService, JdbcTemplate jdbcTemplate) {
        this.docSetService = docSetService;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Creates a bundle row and adopts it for the post-test sweep. */
    DocSetInfo createSet(long projectId, String name, String note) {
        DocSetInfo set = docSetService.create(projectId, name, note);
        createdSetIds.add(set.id());
        return set;
    }

    /** Membership write through the facade under test (adopted rows only). */
    int assign(long setId, List<Long> documentIds) {
        return docSetService.assign(setId, documentIds);
    }

    /** Current lifecycle status of a fixture document row. */
    int status(long documentId) {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, documentId);
        return value == null ? -1 : value;
    }

    /** Books a document row of the given lifecycle status (1 = parsed). */
    long fixtureDocument(long projectId, String name, int status) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, status) "
                        + "VALUES (?, ?, 'docx', ?, 1, ?) RETURNING id",
                Long.class, projectId, name, "docset-fixture-hash-" + UUID.randomUUID(), status);
        if (id == null) {
            throw new IllegalStateException("fixture document insert returned no id");
        }
        createdDocumentIds.add(id);
        return id;
    }

    /** Sweeps exactly the rows this test booked. */
    void clean() {
        if (!createdDocumentIds.isEmpty()) {
            jdbcTemplate.update("DELETE FROM tp_document WHERE id = ANY(?)",
                    (Object) createdDocumentIds.toArray(Long[]::new));
            createdDocumentIds.clear();
        }
        if (!createdSetIds.isEmpty()) {
            jdbcTemplate.update("DELETE FROM tp_doc_set WHERE id = ANY(?)",
                    (Object) createdSetIds.toArray(Long[]::new));
            createdSetIds.clear();
        }
    }
}
