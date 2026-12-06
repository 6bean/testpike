package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema.Feature;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry.FeatureSpec;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry.RerunMode;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The registry must cover every face that has an output contract, and it must
 * tell the truth about re-run wiring: a face without archived input material
 * says so with a reason key instead of offering a path that cannot complete.
 */
class VisionFeatureRegistryTest {

    @Test
    void registersExactlyTheSevenContractFaces() {
        List<FeatureSpec> specs = VisionFeatureRegistry.all();

        assertEquals(Feature.values().length, specs.size(), "every contract face needs a registry row");
        for (int i = 0; i < Feature.values().length; i++) {
            assertEquals(Feature.values()[i].token(), specs.get(i).token(),
                    "registry order and tokens come from the schema enum, not a second list");
        }
    }

    @Test
    void promptFamiliesAreUniqueAndNamespaced() {
        Set<String> families = new HashSet<>();
        for (FeatureSpec spec : VisionFeatureRegistry.all()) {
            assertTrue(spec.promptFamily().startsWith("vision."),
                    "prompt family must live under the vision template domain: " + spec.promptFamily());
            assertTrue(families.add(spec.promptFamily()),
                    "two faces must not share one prompt family: " + spec.promptFamily());
            assertEquals("vision." + spec.token(), spec.promptFamily(),
                    "family token derives from the face token");
        }
    }

    @Test
    void rerunWiringIsStatedHonestly() {
        FeatureSpec summary = VisionFeatureRegistry.spec(Feature.PROTOTYPE_SUMMARY);
        assertEquals(RerunMode.DISPATCH, summary.rerunMode());
        assertEquals(VisionFeatureRegistry.DOOR_DOCUMENT_IMAGE, summary.rerunDoor());

        assertEquals(RerunMode.FACE_RERUN,
                VisionFeatureRegistry.spec(Feature.VISUAL_LOCATE).rerunMode());
        assertEquals(RerunMode.FACE_RERUN,
                VisionFeatureRegistry.spec(Feature.POPUP_LEARN).rerunMode());
        assertEquals(VisionFeatureRegistry.DOOR_FACE_RERUN,
                VisionFeatureRegistry.spec(Feature.VISUAL_LOCATE).rerunDoor());

        int dispatch = 0;
        int faceRerun = 0;
        for (FeatureSpec spec : VisionFeatureRegistry.all()) {
            if (spec.rerunMode() != RerunMode.NO_DOOR) {
                assertFalse(spec.rerunDoor().isBlank(), "a re-runnable face must name its door");
                assertTrue(spec.rerunnable(), "a face with a door is re-runnable");
                if (spec.rerunMode() == RerunMode.DISPATCH) {
                    dispatch++;
                } else {
                    faceRerun++;
                }
                continue;
            }
            assertTrue(spec.rerunDoor().startsWith("vision.rerun."),
                    "an unwired face must carry a reason key, got: " + spec.rerunDoor());
            assertFalse(spec.rerunnable(), "a face without a door must not offer one");
        }
        assertEquals(1, dispatch,
                "the picture re-transcription door is one face; a second dispatch token means"
                        + " either the door landed (update this count) or a fake path was offered");
        assertEquals(4, faceRerun,
                "the ledger re-runs the four faces whose picture and input context it archived"
                        + " (locate/popup with the context-archive slice, chat picture and failure"
                        + " screenshot with the material-archive slice); flipping another face here"
                        + " means its archive slice landed first");
    }

    @Test
    void unknownFaceIsRefusedWithConsequence() {
        IllegalArgumentException byToken = assertThrows(IllegalArgumentException.class,
                () -> VisionFeatureRegistry.spec("no-such-face"));
        assertTrue(byToken.getMessage().contains("consequence="),
                "a refusal names what the caller loses");

        assertThrows(IllegalArgumentException.class, () -> VisionFeatureRegistry.spec((String) null));
    }

    @Test
    void targetTypesStayWithinTheRegisteredVocabulary() {
        Set<String> targets = new HashSet<>(List.of(
                VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE,
                VisionFeatureRegistry.TARGET_CHAT_TURN,
                VisionFeatureRegistry.TARGET_EXECUTION_FAILURE,
                VisionFeatureRegistry.TARGET_POPUP_RULE));
        for (FeatureSpec spec : VisionFeatureRegistry.all()) {
            assertTrue(targets.contains(spec.targetType()),
                    "target type must be a business object kind, got: " + spec.targetType());
        }
    }

    @Test
    void digestIdentifiesMaterialAndNeverInventsAMatch() {
        String first = VisionRunLedger.digest(new byte[] {1, 2, 3});
        assertEquals(first, VisionRunLedger.digest(new byte[] {1, 2, 3}));
        assertFalse(first.equals(VisionRunLedger.digest(new byte[] {1, 2, 4})));
        assertEquals(VisionRunLedger.digestText("abc"), VisionRunLedger.digestText("abc"),
                "text material digests stably for an unchanged input");
        assertNull(VisionRunLedger.digestText(null));
        assertNull(VisionRunLedger.digest(null));

        assertTrue(VisionRunLedger.sameInput(first, first));
        assertFalse(VisionRunLedger.sameInput(null, null), "a missing digest never counts as the same input");
        assertFalse(VisionRunLedger.sameInput("", ""));
    }

    @Test
    void terminalStatesCoverTheThreeOutcomes() {
        assertTrue(VisionRunLedger.terminal(VisionRunLedger.STATUS_SUCCEEDED));
        assertTrue(VisionRunLedger.terminal(VisionRunLedger.STATUS_FAILED));
        assertTrue(VisionRunLedger.terminal(VisionRunLedger.STATUS_REFUSED));
        assertFalse(VisionRunLedger.terminal(VisionRunLedger.STATUS_RUNNING));
    }
}
