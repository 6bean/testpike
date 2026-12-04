package com.sixbean.testpike.aiservice.vision.domain.component;

import com.sixbean.testpike.aiservice.doc.domain.component.VisionOutputSchema;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.sixbean.testpike.aiservice.vision.domain.component.VisionSeedSqlBodies.dollarQuotedBodies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Industry-standard default wording for the six vision faces that read a
 * picture through the vision model.
 *
 * <p>The published family rows carry one mandatory checklist per face: an
 * explicit role, a no-fabrication clause, an uncertainty placeholder, the eight
 * control states, the exact answer structure, a self-check list, and the answer
 * language following the user. This test pins that checklist on the seed rows
 * themselves, so a later wording edit cannot silently drop a clause, and it
 * pins the rollback path: retiring the newest published row puts the older
 * published row back in charge with no code change.
 */
class VisionPromptIndustryStandardTest {

    private static final Path STANDARD_SEED =
            Path.of("..", "db", "migration", "V828__vision_prompt_family_industry_standard.sql");

    /** Faces reworded by this seed, in file order. */
    private static final List<VisionOutputSchema.Feature> FACES = List.of(
            VisionOutputSchema.Feature.VISUAL_LOCATE,
            VisionOutputSchema.Feature.USER_IMAGE,
            VisionOutputSchema.Feature.FAILURE_SCREENSHOT,
            VisionOutputSchema.Feature.POPUP_LEARN,
            VisionOutputSchema.Feature.FAILURE_ATTRIBUTION,
            VisionOutputSchema.Feature.VERBATIM_TRANSCRIPT);

    /** The eight control states every face must be told to read. */
    private static final List<String> CONTROL_STATES = List.of(
            "default", "hover", "clicked", "disabled", "read-only", "error", "loading", "empty");

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private final VisionPromptFamilyReader reader = new VisionPromptFamilyReader(coreGateway);

    @Test
    void everyFaceSeedsOnePublishedSecondVersionWithItsOwnStructure() throws IOException {
        String sql = Files.readString(STANDARD_SEED);
        List<String> bodies = dollarQuotedBodies(sql);

        assertEquals(FACES.size(), bodies.size(), "one published row per reworded face");
        assertEquals(FACES.size(), countOf(sql, "ON CONFLICT (name, domain, version) DO NOTHING"),
                "every row is replay-safe");
        for (int index = 0; index < FACES.size(); index++) {
            VisionOutputSchema.Feature face = FACES.get(index);
            String family = face.token() + "-directives";
            String structure = face == VisionOutputSchema.Feature.FAILURE_ATTRIBUTION
                    ? "\"classification\":number"
                    : "\"schema\":\"" + VisionOutputSchema.schemaId(face) + "\"";
            assertTrue(sql.contains("('" + family + "', 'vision', 2,"),
                    "seed must publish version 2 of " + family);
            assertTrue(bodies.get(index).contains(structure),
                    "the answer structure of " + face.token() + " must stay the one its consumer reads");
        }
    }

    @Test
    void everyFaceCarriesTheSevenClauseIndustryChecklist() throws IOException {
        List<String> bodies = dollarQuotedBodies(Files.readString(STANDARD_SEED));

        for (int index = 0; index < bodies.size(); index++) {
            String body = bodies.get(index);
            String face = FACES.get(index).token();
            assertTrue(body.startsWith("You "), face + ": the role must open the wording");
            assertTrue(body.contains("Never invent") || body.contains("never invent")
                            || body.contains("Never guess") || body.contains("never guess"),
                    face + ": a no-fabrication clause is mandatory");
            assertTrue(body.contains("[unreadable]"), face + ": an uncertainty placeholder is mandatory");
            assertTrue(body.contains("uncertain"), face + ": uncertain facts need a named place");
            assertTrue(body.contains("Self-check before answering"), face + ": a self-check list is mandatory");
            assertTrue(body.contains("Answer language follows"), face + ": language follows the user");
            for (String state : CONTROL_STATES) {
                assertTrue(body.contains(state), face + ": control state missing: " + state);
            }
        }
    }

    @Test
    void facePinsTheNewestPublishedVersionItRead() {
        when(coreGateway.promptTemplateLatestByStatus("user-image-directives", "vision", 2))
                .thenReturn(familyRow("user-image-directives", 2, "reworded contract"));

        VisionPromptFamilyReader.ResolvedFamily head = reader.resolve(
                VisionOutputSchema.Feature.USER_IMAGE, "builtin contract", null);

        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, head.source());
        assertEquals("2", head.promptVersion(), "the ledger pins the version the model saw");
        assertTrue(head.head().contains("reworded contract"), head.head());
    }

    @Test
    void retiringTheNewestVersionPutsTheOlderPublishedRowBackInCharge() {
        when(coreGateway.promptTemplateLatestByStatus("user-image-directives", "vision", 2))
                .thenReturn(familyRow("user-image-directives", 2, "reworded contract"),
                        familyRow("user-image-directives", 1, "original contract"));

        VisionPromptFamilyReader.ResolvedFamily before = reader.resolve(
                VisionOutputSchema.Feature.USER_IMAGE, "builtin contract", null);
        VisionPromptFamilyReader.ResolvedFamily after = reader.resolve(
                VisionOutputSchema.Feature.USER_IMAGE, "builtin contract", null);

        assertEquals("2", before.promptVersion());
        assertEquals("1", after.promptVersion(), "a rollback is read, never cached");
        assertTrue(after.head().contains("original contract"), after.head());
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    private static CoreGateway.PromptTemplateBrief familyRow(String name, int version, String content) {
        return new CoreGateway.PromptTemplateBrief(1L, name, "vision", version, content, 2);
    }
}
