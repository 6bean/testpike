package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the artifact storage door.
 *
 * <p>Each refusal must carry its dictionary key, the positional values the
 * locale sentence interpolates, the business code that drives the http status,
 * and a fallback sentence that still names the offending input and the repair
 * entry, so a client that cannot resolve the key never shows a dead end.
 */
class ArtifactStorageRefusalsTest {

    private static void assertQuotesExecutionCenter(ServiceException e) {
        assertTrue(e.getMessage().contains(ArtifactStorageRefusals.EXECUTION_CENTER),
                "fallback must quote the execution surface: " + e.getMessage());
    }

    @Test
    void taskRequiredCarriesKeyAndValidationCode() {
        ServiceException e = ArtifactStorageRefusals.taskRequired();
        assertEquals("executor.artifact.task_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("taskId=1024"), "example named: " + e.getMessage());
        assertQuotesExecutionCenter(e);
        assertEquals(0, e.getParams() == null ? 0 : e.getParams().length);
    }

    @Test
    void projectRequiredNamesTheTopBarEntry() {
        ServiceException e = ArtifactStorageRefusals.projectRequired();
        assertEquals("executor.artifact.project_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("top bar"), "top bar named: " + e.getMessage());
        assertTrue(e.getMessage().contains("projectId=7"), "example named: " + e.getMessage());
    }

    @Test
    void viewKeyRequiredCarriesKeyAndExample() {
        ServiceException e = ArtifactStorageRefusals.viewKeyRequired();
        assertEquals("executor.artifact.view_key_required", e.getMessageKey());
        assertTrue(e.getMessage().contains("exec/1024/screenshot_step.png"),
                "example named: " + e.getMessage());
        assertQuotesExecutionCenter(e);
    }

    @Test
    void writeKeyRequiredCarriesKeyAndExample() {
        ServiceException e = ArtifactStorageRefusals.writeKeyRequired();
        assertEquals("executor.artifact.write_key_required", e.getMessageKey());
        assertTrue(e.getMessage().contains("artifacts/run-7/report.html"),
                "example named: " + e.getMessage());
    }

    @Test
    void keyRequiredIsTheSingleWriteGuard() {
        ServiceException e = ArtifactStorageRefusals.keyRequired();
        assertEquals("executor.artifact.key_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertQuotesExecutionCenter(e);
    }

    @Test
    void notFoundCarriesTheKeyAsParameter() {
        ServiceException e = ArtifactStorageRefusals.notFound("exec/9/screenshot_a.png");
        assertEquals("executor.artifact.not_found", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.NOT_FOUND), e.getCode());
        assertArrayEquals(new Object[]{"exec/9/screenshot_a.png"}, e.getParams());
        assertTrue(e.getMessage().contains("exec/9/screenshot_a.png"),
                "offending key echoed: " + e.getMessage());
        assertQuotesExecutionCenter(e);
    }

    @Test
    void readFailedCarriesUpstreamReasonAndExecutorPoolPointer() {
        ServiceException e = ArtifactStorageRefusals.readFailed("connection reset");
        assertEquals("executor.artifact.read_failed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertArrayEquals(new Object[]{"connection reset"}, e.getParams());
        assertQuotesExecutionCenter(e);
        assertTrue(e.getMessage().contains(ArtifactStorageRefusals.EXECUTOR_POOL),
                "pool self-check pointer named: " + e.getMessage());
    }
}
