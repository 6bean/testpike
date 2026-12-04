package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the document-set grouping facade that the extension round builds on:
 * a set bundles documents inside one project, assigning is idempotent, a
 * foreign-project document is refused naming both sides, and deleting a set
 * detaches its documents instead of touching them. Fixtures are self-built
 * rows cleaned up per id; the pre-set columns of untouched documents never
 * move (the single-document path stays byte-identical).
 */
@SpringBootTest(classes = CoreApplication.class)
class DocSetServiceTest {

    private static final long PROJECT_A = 900751L;
    private static final long PROJECT_B = 900752L;
    private static final long PROJECT_C = 900753L;

    @Autowired
    private DocSetService docSetService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DocSetFixtureSupport fixtures;

    @AfterEach
    void cleanFixtures() {
        fixtures.clean();
    }

    private DocSetInfo createSet(long projectId, String name, String note) {
        return fixtures.createSet(projectId, name, note);
    }

    private long fixtureDocument(long projectId) {
        return fixtures.fixtureDocument(projectId, "docset-fixture.docx", 0);
    }

    private Long setIdOf(long documentId) {
        return jdbcTemplate.queryForObject(
                "SELECT set_id FROM tp_document WHERE id = ?", Long.class, documentId);
    }

    @Test
    void createRejectsBlankOrOversizedName() {
        ServiceException blank = assertThrows(ServiceException.class,
                () -> createSet(PROJECT_A, "   ", null));
        assertTrue(blank.getMessage().contains("名称"),
                "blank-name refusal must name the offending field, got: " + blank.getMessage());

        assertThrows(ServiceException.class,
                () -> createSet(PROJECT_A, "n".repeat(256), null));
    }

    @Test
    void setLifecycleCreatesListsRenamesAndDeletes() {
        DocSetInfo first = createSet(PROJECT_A, "Sprint-1 materials", "first bundle");
        DocSetInfo second = createSet(PROJECT_A, "Sprint-2 materials", null);
        createSet(PROJECT_B, "Other project bundle", null);

        assertEquals("Sprint-1 materials", first.name());
        assertEquals("first bundle", first.note());
        assertEquals(0, first.documentCount());

        PageResult<DocSetInfo> page = docSetService.list(PROJECT_A, 1, 20);
        List<String> names = page.list().stream().map(DocSetInfo::name).toList();
        assertTrue(names.contains("Sprint-1 materials") && names.contains("Sprint-2 materials"),
                "list must return the project's own sets, got: " + names);
        assertFalse(names.contains("Other project bundle"),
                "list must not leak sets of another project");
        assertTrue(page.total() >= 2);

        PageResult<DocSetInfo> tight = docSetService.list(PROJECT_A, 1, 1);
        assertEquals(1, tight.list().size(), "list endpoint must honour the page size");
        assertTrue(tight.total() >= 2, "total must report the full count behind the page");

        DocSetInfo renamed = docSetService.rename(first.id(), "Sprint-1 final", null);
        assertEquals("Sprint-1 final", renamed.name());
        assertNull(renamed.note(), "renaming without a note clears the free-text note");

        docSetService.delete(second.id());
        List<Long> afterDelete = docSetService.list(PROJECT_A, 1, 20).list().stream()
                .map(DocSetInfo::id).toList();
        assertFalse(afterDelete.contains(second.id()), "deleted set must drop out of the list");
        assertThrows(ServiceException.class, () -> docSetService.rename(second.id(), "ghost", null),
                "renaming a deleted set must be refused naming the id");
    }

    @Test
    void setRowReportsExtractionCoverage() {
        DocSetInfo set = createSet(PROJECT_A, "Coverage bundle", null);
        long parsed = fixtureDocument(PROJECT_A);
        long extracted = fixtures.fixtureDocument(PROJECT_A, "docset-extracted.docx", 4);
        long extracting = fixtures.fixtureDocument(PROJECT_A, "docset-extracting.docx", 3);

        docSetService.assign(set.id(), List.of(parsed, extracted, extracting));

        DocSetInfo row = docSetService.get(set.id());
        assertEquals(3, row.documentCount(), "membership count stays the whole set");
        assertEquals(1, row.extractedCount(), "a document settled at status 4 counts as extracted");
        assertEquals(1, row.extractingCount(), "a document still running at status 3 counts as in flight");
    }

    @Test
    void assignBooksDocumentsAndReplayWritesNothing() {
        DocSetInfo set = createSet(PROJECT_A, "Assign bundle", null);
        long documentId = fixtureDocument(PROJECT_A);

        int changed = docSetService.assign(set.id(), List.of(documentId));
        assertEquals(1, changed);
        assertEquals(set.id(), setIdOf(documentId));

        DocSetInfo reloaded = docSetService.list(PROJECT_A, 1, 20).list().stream()
                .filter(s -> s.id().equals(set.id())).findFirst().orElseThrow();
        assertEquals(1, reloaded.documentCount(), "the set row must report its live membership");

        // R28 sibling rule: replaying the same membership is a no-op, not a
        // rewritten timestamp.
        java.sql.Timestamp before = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_document WHERE id = ?", java.sql.Timestamp.class, documentId);
        int replayed = docSetService.assign(set.id(), List.of(documentId));
        assertEquals(0, replayed, "assigning a document to the set it already belongs to writes nothing");
        java.sql.Timestamp after = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_document WHERE id = ?", java.sql.Timestamp.class, documentId);
        assertEquals(before, after, "the no-op replay must freeze the row timestamp");

        int moved = docSetService.unassign(PROJECT_A, List.of(documentId));
        assertEquals(1, moved);
        assertNull(setIdOf(documentId), "unassign detaches the document");
        assertEquals(0, docSetService.unassign(PROJECT_A, List.of(documentId)),
                "unassigning an already-detached document writes nothing");
    }

    @Test
    void assignRejectsForeignProjectAndMissingDocument() {
        DocSetInfo set = createSet(PROJECT_A, "Scoped bundle", null);
        long foreign = fixtureDocument(PROJECT_B);
        long missingId = 987654321L;

        ServiceException mismatch = assertThrows(ServiceException.class,
                () -> docSetService.assign(set.id(), List.of(foreign)));
        assertTrue(mismatch.getMessage().contains(String.valueOf(foreign)),
                "the refusal must name the offending document id, got: " + mismatch.getMessage());
        assertNull(setIdOf(foreign), "a refused assign leaves the document untouched");

        ServiceException missing = assertThrows(ServiceException.class,
                () -> docSetService.assign(set.id(), List.of(missingId)));
        assertTrue(missing.getMessage().contains(String.valueOf(missingId)),
                "the refusal must name the unknown document id, got: " + missing.getMessage());

        assertThrows(ServiceException.class,
                () -> docSetService.assign(987654320L, List.of(fixtureDocument(PROJECT_A))),
                "assigning into an unknown set must be refused naming the set id");
    }

    @Test
    void deleteSetDetachesDocumentsWithoutDeletingThem() {
        DocSetInfo set = createSet(PROJECT_A, "Doomed bundle", null);
        long documentId = fixtureDocument(PROJECT_A);
        docSetService.assign(set.id(), List.of(documentId));

        docSetService.delete(set.id());

        assertNull(setIdOf(documentId), "deleting the set detaches its documents");
        Integer stillThere = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document WHERE id = ?", Integer.class, documentId);
        assertEquals(1, stillThere, "deleting the set must never delete the documents themselves");
    }

    @Test
    void uploadGateRoutesEmptyChoiceToTheDefaultSetAndRejectsForeignSet() {
        DocSetInfo set = createSet(PROJECT_A, "Upload gate bundle", null);

        // Contract since the upload dialog became mandatory: an empty choice
        // folds into the project's default set (created lazily, exactly one
        // per project), so repeated empty uploads converge on the same id.
        // A dedicated project keeps this fixture from leaking a default row
        // into the directory assertions of the other tests.
        Long defaultId = docSetService.requireSetForUpload(PROJECT_C, null);
        assertNotNull(defaultId, "an empty choice lands in the project default set");
        assertEquals(defaultId, docSetService.requireSetForUpload(PROJECT_C, null),
                "repeated empty uploads reuse the same default set");
        jdbcTemplate.update("DELETE FROM tp_doc_set WHERE id = ?", defaultId);

        assertEquals(set.id(), docSetService.requireSetForUpload(PROJECT_A, set.id()),
                "a validated set id flows through untouched");

        ServiceException foreign = assertThrows(ServiceException.class,
                () -> docSetService.requireSetForUpload(PROJECT_B, set.id()));
        assertTrue(foreign.getMessage().contains(String.valueOf(set.id())),
                "the refusal must name the offending set id, got: " + foreign.getMessage());

        assertThrows(ServiceException.class,
                () -> docSetService.requireSetForUpload(PROJECT_A, 987654319L),
                "an unknown set id must be refused, never silently ignored");
    }

    @Test
    void getReadsOneSetAndRefusesUnknownIdNamingIt() {
        DocSetInfo set = createSet(PROJECT_A, "Single read bundle", "read note");

        DocSetInfo read = docSetService.get(set.id());
        assertEquals(set.id(), read.id());
        assertEquals(PROJECT_A, read.projectId(), "the row must carry its owning project for the facade guard");
        assertEquals("Single read bundle", read.name());

        ServiceException missing = assertThrows(ServiceException.class,
                () -> docSetService.get(987654399L));
        assertTrue(missing.getMessage().contains("987654399"),
                "the refusal must name the requested id, got: " + missing.getMessage());
        assertTrue(missing.getMessage().contains("文档管理"),
                "the refusal must name the entry page, got: " + missing.getMessage());
    }

    @Test
    void unassignIsScopedToTheDeclaredProject() {
        DocSetInfo set = createSet(PROJECT_A, "Scoped detach", null);
        long own = fixtureDocument(PROJECT_A);
        long foreign = fixtureDocument(PROJECT_B);
        docSetService.assign(set.id(), List.of(own));

        ServiceException mismatch = assertThrows(ServiceException.class,
                () -> docSetService.unassign(PROJECT_B, List.of(own)));
        assertTrue(mismatch.getMessage().contains(String.valueOf(own)),
                "the refusal must name the foreign document id, got: " + mismatch.getMessage());
        assertEquals(set.id(), setIdOf(own), "a refused detach must leave the row untouched");

        ServiceException missing = assertThrows(ServiceException.class,
                () -> docSetService.unassign(PROJECT_A, List.of(987654322L)));
        assertTrue(missing.getMessage().contains("987654322"),
                "an unknown document must be refused naming the id, got: " + missing.getMessage());

        assertEquals(0, docSetService.unassign(PROJECT_B, List.of(foreign)),
                "detaching a free document of the right project writes nothing");
        assertEquals(1, docSetService.unassign(PROJECT_A, List.of(own)));
        assertNull(setIdOf(own));
    }
}
