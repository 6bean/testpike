package com.sixbean.testpike.admin.cases.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.api.dto.BatchDeleteCasesRequest;
import com.sixbean.testpike.admin.cases.api.dto.BatchDeleteCasesResultView;
import com.sixbean.testpike.admin.cases.api.dto.CaseView;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CaseBatchDeleteTest {

    private static final long PROJECT = 11L;
    private static final String CEILING_KEY = "case.batch-delete.max-ids";

    private final CaseControllerTestRig rig = new CaseControllerTestRig();

    @BeforeEach
    void shippedCeilingAndLogin() {
        when(rig.configValues.getValue(eq(CEILING_KEY), anyString())).thenReturn("200");
        UserContext.set(new CurrentUser(7L, "u", "Name", "Dept", List.of("TEST_LEAD"), 0L, null));
    }

    @AfterEach
    void clearUser() {
        UserContext.clear();
    }

    private void givenCase(long caseId, long projectId) {
        when(rig.coreCaseClient.getCase(caseId)).thenReturn(new CaseView(caseId, "TC-" + caseId, projectId,
                "Title", null, null, 2, 0, "WEB", 3, null, 5, null, null,
                1, null, 7L, null, null, List.of(), List.of(), 0, null, null, null, 0, null, null, null, null));
    }

    @Test
    void emptySelectionRefusedWithoutCoreCalls() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.controller.batchDelete(new BatchDeleteCasesRequest(PROJECT, List.of(), null)));
        assertEquals("case.batchDeleteNone", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("Test Cases"), refusal.getMessage());
        verify(rig.coreCaseClient, never()).deleteCaseInBatch(anyLong(), anyInt());
    }

    @Test
    void selectionAboveShippedCeilingRefusedAndNamed() {
        List<Long> ids = LongStream.rangeClosed(1, 201).boxed().toList();
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.controller.batchDelete(new BatchDeleteCasesRequest(PROJECT, ids, null)));
        assertTrue(refusal.getMessage().contains("201"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains("200"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains(CEILING_KEY), refusal.getMessage());
        verify(rig.coreCaseClient, never()).deleteCaseInBatch(anyLong(), anyInt());
    }

    @Test
    void ceilingIsReadHotPerRequest() {
        when(rig.configValues.getValue(eq(CEILING_KEY), anyString())).thenReturn("2");
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.controller.batchDelete(new BatchDeleteCasesRequest(PROJECT, List.of(1L, 2L, 3L), null)));
        assertTrue(refusal.getMessage().contains("3"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains("2"), refusal.getMessage());
        verify(rig.coreCaseClient, never()).deleteCaseInBatch(anyLong(), anyInt());
    }

    @Test
    void oneUnauthorizedCaseVoidsTheWholeBatch() {
        givenCase(101L, PROJECT);
        givenCase(102L, 99L);
        doThrow(new ServiceException("Project 99 can only be changed by its owner", BizErrorCode.FORBIDDEN))
                .when(rig.guard).assertCanDeleteCase(any(), eq(99L));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.controller.batchDelete(new BatchDeleteCasesRequest(PROJECT, List.of(101L, 102L), null)));

        assertEquals("case.batchDeleteForbidden", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("102"), refusal.getMessage());
        verify(rig.coreCaseClient, never()).deleteCaseInBatch(anyLong(), anyInt());
    }

    @Test
    void perItemFailuresCollectedWhileSiblingsSucceed() {
        givenCase(101L, PROJECT);
        givenCase(102L, PROJECT);
        when(rig.coreCaseClient.deleteCaseInBatch(101L, 2)).thenReturn(101L);
        when(rig.coreCaseClient.deleteCaseInBatch(102L, 2)).thenThrow(new ServiceException(
                "Case 102 is already out of the project", BizErrorCode.NOT_FOUND)
                .withMessageKey("case.notFound"));

        Response<BatchDeleteCasesResultView> response = rig.controller.batchDelete(
                new BatchDeleteCasesRequest(PROJECT, List.of(101L, 102L), "cleanup"));

        BatchDeleteCasesResultView result = response.getData();
        assertEquals(2, result.total());
        assertEquals(1, result.succeeded());
        assertEquals(1, result.failures().size());
        assertEquals(102L, result.failures().get(0).caseId());
        assertEquals("case.notFound", result.failures().get(0).messageKey());
        verify(rig.coreCaseClient).deleteCaseInBatch(101L, 2);
    }
}
