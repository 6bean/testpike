package com.sixbean.testpike.core.document.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.service.DocSetService;
import com.sixbean.testpike.core.document.domain.service.DocumentExtractionService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Internal door of the document-set grouping facade. Thin on purpose: every
 * guard lives in {@link DocSetService} so the admin bridge and the MCP tool
 * share one verdict source (no second check per facade).
 */
@RestController
@RequestMapping("/internal/doc-sets")
public class DocSetInternalController {

    private final DocSetService docSetService;
    private final DocumentExtractionService documentExtractionService;

    public DocSetInternalController(DocSetService docSetService,
                                    DocumentExtractionService documentExtractionService) {
        this.docSetService = docSetService;
        this.documentExtractionService = documentExtractionService;
    }

    @PostMapping
    public Response<DocSetInfo> create(@RequestParam long projectId,
                                       @RequestParam String name,
                                       @RequestParam(required = false) String note) {
        return Response.builderSuccess(docSetService.create(projectId, name, note));
    }

    /** Single-set read door: the admin bridge authorises id-addressed
     *  mutations against the project this row reports, never a caller-declared
     *  one, so this leg must stay on the facade path. */
    @GetMapping("/{id}")
    public Response<DocSetInfo> get(@PathVariable long id) {
        return Response.builderSuccess(docSetService.get(id));
    }

    /** Joint-extraction read door: member documents in the set's own order
     *  (row id ascending) as {id, name} rows. The ordering rule lives once,
     *  in DocSetService; no consumer re-sorts it. */
    @GetMapping("/{id}/documents")
    public Response<List<Map<String, Object>>> documents(@PathVariable long id) {
        return Response.builderSuccess(docSetService.documents(id));
    }

    /** Joint dispatch door: validates the whole set, then rides the existing
     *  single-document status machine on the main document (02 POST
     *  /ai/doc-sets/{id}/extract on the user side). */
    @PostMapping("/{id}/extract")
    public Response<DocumentInfo> extract(@PathVariable long id,
                                          @RequestParam(required = false) String modelHint) {
        return Response.builderSuccess(
                documentExtractionService.extractSet(OperatorContext.currentOperatorId(), id, modelHint));
    }

    @GetMapping
    public Response<PageResult<DocSetInfo>> list(@RequestParam long projectId,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        return Response.builderSuccess(docSetService.list(projectId, page, size));
    }

    @PatchMapping("/{id}")
    public Response<DocSetInfo> rename(@PathVariable long id,
                                       @RequestParam String name,
                                       @RequestParam(required = false) String note) {
        return Response.builderSuccess(docSetService.rename(id, name, note));
    }

    @DeleteMapping("/{id}")
    public Response<Void> delete(@PathVariable long id) {
        docSetService.delete(id);
        return Response.builderSuccess(null);
    }

    @PostMapping("/{id}/assign")
    public Response<Map<String, Integer>> assign(@PathVariable long id,
                                                 @RequestBody List<Long> documentIds) {
        return Response.builderSuccess(Map.of("changed", docSetService.assign(id, documentIds)));
    }

    @PostMapping("/unassign")
    public Response<Map<String, Integer>> unassign(@RequestParam long projectId,
                                                  @RequestBody List<Long> documentIds) {
        return Response.builderSuccess(Map.of("changed", docSetService.unassign(projectId, documentIds)));
    }
}
