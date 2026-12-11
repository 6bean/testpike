package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessGovernanceView;
import com.sixbean.testpike.core.apiaccess.domain.component.RowOwnershipDoor;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Document family bridge on the read door: the governance row names "document"/"id" and this
 * bridge turns that row id into the owning project through the one existing document detail read
 * (never a second ownership query). The door then applies its shared membership decision.
 * Properties held here: the entity name routes, numeric and string id forms both resolve, a
 * missing row resolves to nothing (fail closed), a foreign project is refused, unrelated service
 * problems are not swallowed, and a non-numeric argument never reaches the service.
 */
class DocumentRowProjectLookupTest {

    private static final long DOCUMENT_ID = 601L;
    private static final long OWNING_PROJECT = 9L;
    private static final long OPERATOR = 42L;

    private DocumentService documentService;
    private DocumentRowProjectLookup lookup;

    @BeforeEach
    void setUp() {
        documentService = mock(DocumentService.class);
        lookup = new DocumentRowProjectLookup(documentService);
    }

    private static DocumentInfo documentRow(Long projectId) {
        return new DocumentInfo(DOCUMENT_ID, projectId, "requirement-spec.docx", "docx", null,
                2048L, "documents/601", 2, 12, null, "TEST_SPEC",
                true, true, true, 1, null, null, null, null, null);
    }

    @Test
    void entityNameRoutesTheDoorToThisBridge() {
        when(documentService.get(DOCUMENT_ID)).thenReturn(documentRow(OWNING_PROJECT));
        RowOwnershipDoor.assertEntityNameRoutes(lookup, "document", anchoredDocumentRow(),
                "id", DOCUMENT_ID, OWNING_PROJECT, OPERATOR);
    }

    @Test
    void existingDocumentResolvesToItsOwningProject() {
        when(documentService.get(DOCUMENT_ID)).thenReturn(documentRow(OWNING_PROJECT));
        assertEquals(List.of(OWNING_PROJECT), lookup.ownerProjectIds(DOCUMENT_ID));
        assertEquals(List.of(OWNING_PROJECT), lookup.ownerProjectIds("601"),
                "path arguments arrive as strings and must resolve like numbers");
    }

    @Test
    void missingDocumentResolvesToNothing() {
        when(documentService.get(999L)).thenThrow(
                new ServiceException("document not found", BizErrorCode.NOT_FOUND));
        RowOwnershipDoor.assertMissingRowIsRefused(lookup, anchoredDocumentRow(),
                "id", 999L, OPERATOR);
    }

    @Test
    void documentOfAnotherProjectIsRefusedByTheDoor() {
        when(documentService.get(DOCUMENT_ID)).thenReturn(documentRow(OWNING_PROJECT));
        assertNotNull(RowOwnershipDoor.door(OPERATOR, false, lookup)
                        .problem(anchoredDocumentRow(), OPERATOR, Map.of("id", DOCUMENT_ID)),
                "an operator outside the owning project must be refused");
    }

    @Test
    void unrelatedServiceProblemsAreNotSwallowed() {
        when(documentService.get(DOCUMENT_ID)).thenThrow(new ServiceException("db down", 500));
        assertThrows(ServiceException.class, () -> lookup.ownerProjectIds(DOCUMENT_ID),
                "only the not-found verdict may be folded into an unresolvable row");
    }

    @Test
    void nonNumericArgumentIsNotResolvableAndNeverReachesTheService() {
        RowOwnershipDoor.assertNonNumericArgumentIsInert(lookup, "abc", null);
        verifyNoInteractions(documentService);
    }

    private ApiAccessGovernanceView anchoredDocumentRow() {
        return new ApiAccessGovernanceView("GET /internal/documents/{id}", true, true,
                null, null, "document", "id");
    }

    @Test
    void doorServesAMemberThroughTheRealBridge() {
        when(documentService.get(DOCUMENT_ID)).thenReturn(documentRow(OWNING_PROJECT));
        assertNull(RowOwnershipDoor.door(OPERATOR, true, lookup)
                        .problem(anchoredDocumentRow(), OPERATOR, Map.of("id", "601")),
                "the routed bridge must keep the door's member verdict open");
    }
}
