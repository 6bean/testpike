package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.apiaccess.domain.component.RowIdValues;
import com.sixbean.testpike.core.apiaccess.domain.component.RowOwnershipReads;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Document family bridge from a governed read row to the project that owns it.
 *
 * <p>The document detail read already answers "which project does this document belong to" (the
 * isolation column ships on every document read), so the bridge delegates to it instead of
 * opening a second ownership query; the shared bridge read folds not-found into an unresolvable
 * row and lets every other service problem through untouched.
 */
@Component
public class DocumentRowProjectLookup implements RowProjectLookup {

    private final DocumentService documentService;

    public DocumentRowProjectLookup(DocumentService documentService) {
        this.documentService = documentService;
    }

    @Override
    public String entity() {
        return "document";
    }

    @Override
    public List<Long> ownerProjectIds(Object rowIdValue) {
        Long documentId = RowIdValues.longOrNull(rowIdValue);
        if (documentId == null) {
            return null;
        }
        return RowOwnershipReads.gatedBy(
                RowOwnershipReads.rowOrAbsent(() -> documentService.get(documentId).projectId()));
    }
}
