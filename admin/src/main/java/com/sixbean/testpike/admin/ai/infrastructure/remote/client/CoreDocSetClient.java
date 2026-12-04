package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.DocSetInfoView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.project.api.dto.PageView;

import java.util.List;
import java.util.Map;

/**
 * Admin leg to the core document-set grouping facade. The bridge carries the
 * caller's intent only — every shape/ownership/membership verdict stays in
 * DocSetService inside core (one verdict source, no facade-side re-checks).
 */
public interface CoreDocSetClient {

    DocSetInfoView create(long projectId, String name, String note);

    PageView<DocSetInfoView> list(long projectId, int page, int size);

    DocSetInfoView get(long id);

    DocSetInfoView rename(long id, String name, String note);

    void delete(long id);

    /** Moves documents into the set; core validates project scope naming the offender. */
    Map<String, Integer> assign(long id, List<Long> documentIds);

    /** Detaches documents within the declared project scope; core refuses foreign rows. */
    Map<String, Integer> unassign(long projectId, List<Long> documentIds);

    /** Joint-extraction leg: core validates the whole set, then dispatches one
     *  extraction over the bundled documents riding the existing single-document
     *  status machine on the set's main document. The optional model hint is
     *  forwarded as sent — the bridge never invents a default. */
    DocumentInfoView extract(long id, String modelHint);
}
