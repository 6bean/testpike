package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;

import java.util.List;

/**
 * Document-set grouping facade. A set bundles several
 * material documents of one project so later joint extraction, cross-document
 * linking and merging can operate on the bundle as a unit. Membership is a
 * nullable key on the document row itself: a document without a set keeps the
 * single-document path byte-identical, and deleting a set detaches its
 * documents instead of cascading into them.
 */
public interface DocSetService {

    /** Creates a named bundle inside one project; blank or oversized names are refused. */
    DocSetInfo create(long projectId, String name, String note);

    /**
     * Reads one bundle by id. Unknown ids are refused naming the id and the
     * owning page — the facade guard needs the row's project to authorise,
     * so this is the read door every id-addressed mutation goes through.
     */
    DocSetInfo get(long id);

    /** Paged bundle list scoped to one project (id order, newest pages last). */
    PageResult<DocSetInfo> list(long projectId, int page, int size);

    /**
     * Renames a bundle and replaces its free-text note (null note = clear).
     * Unknown ids are refused naming the id.
     */
    DocSetInfo rename(long id, String name, String note);

    /** Deletes a bundle; its documents are detached by the database (SET NULL). */
    void delete(long id);

    /**
     * Moves documents into the set. Every id must exist and live in the same
     * project as the set — a foreign or unknown document is refused naming it,
     * and a refused call leaves every row untouched. Re-assigning a document
     * that already belongs to this set writes nothing (no-op replay).
     *
     * @return the number of document rows actually changed
     */
    int assign(long setId, List<Long> documentIds);

    /**
     * Detaches documents from whichever set holds them (the single-document
     * path again). Already-detached ids write nothing. The declared project
     * scopes the call: an id that lives in another project or does not exist
     * is refused naming it, so a facade caller can never detach rows it has
     * no verdict over.
     *
     * @return the number of document rows actually changed
     */
    int unassign(long projectId, List<Long> documentIds);

    /**
     * Read-only member list of one set in the joint-extraction order
     * (row id ascending), each entry an {id, name} map. This is the single
     * source the ai-service consumer reads to fold a set's chunks; the
     * ordering rule is declared here so no second door re-sorts it.
     */
    List<java.util.Map<String, Object>> documents(long setId);

    /**
     * The single upload gate every doc.upload facade (admin, internal, MCP)
     * must call before booking a new document row: null is routed into the
     * project default set (resolve-or-create), so no upload can silently end
     * up without set attribution; a set id is validated to exist and to
     * belong to the uploading project, else the call is refused naming both
     * sides. There must be no second copy of this check in any facade.
     */
    Long requireSetForUpload(long projectId, Long setId);
}
