package com.sixbean.testpike.admin.vision.api.controller;

import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.admin.vision.api.dto.VisionFeatureView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRerunReceiptView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRunView;
import com.sixbean.testpike.admin.vision.infrastructure.remote.client.VisionAiClient;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Vision ledger facade bridge contract. The bridge composes and forwards only:
 * filters and limits reach ai-service untouched, rows and receipts echo back
 * name-for-name, and every door rides one of the two dedicated document keys.
 * The real admin to ai-service to database chain is covered by the batch
 * close spectrum, not here.
 */
class VisionRunBridgeTest {

    private final VisionAiClient visionClient = mock(VisionAiClient.class);
    private final VisionRunController controller = new VisionRunController(visionClient);

    @Test
    void runsDoorForwardsFiltersAndEchoesRowsUntouched() {
        VisionRunView row = new VisionRunView(11L, "prototype-summary", "document-image", "901",
                "digest-a", "v3", "vision-model", "succeeded", "{\"sections\":[]}", null, null,
                120, 80, 1450, Instant.parse("2026-12-03T10:00:00Z"),
                Instant.parse("2026-12-03T10:00:02Z"));
        when(visionClient.runs("prototype-summary", "document-image", "901", 5))
                .thenReturn(List.of(row));

        var result = controller.runs("prototype-summary", "document-image", "901", 5);

        assertEquals(List.of(row), result.getData());
        verify(visionClient).runs(eq("prototype-summary"), eq("document-image"), eq("901"), eq(5));
    }

    @Test
    void runsDoorKeepsFiltersOptional() {
        when(visionClient.runs(isNull(), isNull(), isNull(), anyInt())).thenReturn(List.of());

        controller.runs(null, null, null, 20);

        verify(visionClient).runs(isNull(), isNull(), isNull(), eq(20));
    }

    @Test
    void featuresDoorEchoesRegistryOrderAndDoorTokens() {
        List<VisionFeatureView> rows = List.of(
                new VisionFeatureView("prototype-summary", "document-image", "vision.prototype-summary",
                        true, "dispatch", "document-image-retranscribe"),
                new VisionFeatureView("visual-locate", "execution", "vision.visual-locate",
                        false, "none", "vision.rerun.no-door.visual-locate"));
        when(visionClient.features()).thenReturn(rows);

        assertEquals(rows, controller.features().getData());
    }

    @Test
    void rerunDoorEchoesExistingDoorToken() {
        VisionRerunReceiptView receipt = new VisionRerunReceiptView("existing-door", 11L,
                "prototype-summary", "document-image", "901", "document-image-retranscribe",
                null, Map.of("documentId", "88", "linkId", "901"));
        when(visionClient.rerun(11L)).thenReturn(receipt);

        var result = controller.rerun(11L);

        assertEquals(receipt, result.getData());
        assertEquals("document-image-retranscribe", result.getData().door());
        verify(visionClient).rerun(eq(11L));
    }

    @Test
    void rerunDoorEchoesReasonKeyOfFaceWithoutDoor() {
        VisionRerunReceiptView receipt = new VisionRerunReceiptView("refused", 12L,
                "visual-locate", "execution", "77", null,
                "vision.rerun.no-door.visual-locate", Map.of("feature", "visual-locate"));
        when(visionClient.rerun(12L)).thenReturn(receipt);

        var result = controller.rerun(12L);

        assertTrue(result.getData().reasonKey() != null && result.getData().door() == null);
    }

    @Test
    void everyDoorRidesOneOfTheTwoDocumentVisionKeys() throws NoSuchMethodException {
        assertKey("features", "perm:document:vision-run:view");
        assertKey("runs", "perm:document:vision-run:view", String.class, String.class,
                String.class, int.class);
        assertKey("one", "perm:document:vision-run:view", long.class);
        assertKey("rerun", "perm:document:vision-run:rerun", long.class);
    }

    private void assertKey(String name, String expected, Class<?>... params) throws NoSuchMethodException {
        Method method = VisionRunController.class.getDeclaredMethod(name, params);
        RequirePermission permission = method.getAnnotation(RequirePermission.class);
        assertNotNull(permission, name + " must carry a permission key");
        assertEquals(expected, permission.value(), name + " key mismatch");
    }
}
