package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.webelement.api.dto.WebElementView;
import com.sixbean.testpike.core.webelement.domain.service.WebElementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prototype-control candidate ingestion on the AI save door (multimodal
 * picture chain, piece B1b): when a generated script cites a prototype
 * picture card (the reference-rules source wording, picture id included), every
 * control the card names enters the page element library as a CANDIDATE
 * (state=0) under the script's real goto page, with the evidence note
 * source=prototype imageId=&lt;id&gt; para=&lt;chunk-or-heading&gt;.
 * <p>Ingestion rides the same survey idempotent upsert as the invented-anchor
 * recorder (R40 single source): replays write nothing new, confirmed rows are
 * never demoted, a script without a picture citation touches the ledger zero,
 * and a stale citation degrades honestly (no exception, no rows).
 * <p>Real dev database, no mocks; cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=false")
class WebElementPrototypeCandidateLedgerTest {

    private static final String PAGE = "https://proto-ledger.test/login";

    @Autowired
    private WebElementPrototypeCandidateLedger ledger;
    @Autowired
    private WebElementService webElementService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> fixtureProjectIds = new ArrayList<>();

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        return ProjectFixtureRig.create(jdbcTemplate, projectService, 1L,
                fixtureProjectIds, "原型控件入册项目" + code, code);
    }

    private long newDocument(long projectId) {
        return com.sixbean.testpike.core.support.PrototypeBookingFixtures
                .newDocument(jdbcTemplate, projectId, "原型入册文档");
    }

    /** Plants a transcribed picture asset with its fenced summary card. */
    private long insertDoneImage(long documentId, String heading, String summary) {
        return com.sixbean.testpike.core.support.PrototypeBookingFixtures
                .doneImage(jdbcTemplate, documentId, heading, summary);
    }

    @AfterEach
    void cleanUp() {
        for (long projectId : fixtureProjectIds) {
            com.sixbean.testpike.core.support.PrototypeBookingFixtures
                    .sweepDocuments(jdbcTemplate, projectId);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_web_element WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
        }
        fixtureProjectIds.clear();
    }

    private String pageKey(String url) {
        String authority = url.substring("https://".length());
        int slash = authority.indexOf('/');
        return "https://" + authority.substring(0, slash)
                + (slash < 0 ? "/" : authority.substring(slash));
    }

    private static String actionJson(String steps) {
        return "{\"version\":\"v2\",\"steps\":[" + steps + "]}";
    }

    /** One cited card with three named controls lands three candidate rows. */
    @Test
    void citedCardRegistersEveryControlAsCandidateUnderRealPage() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "```markdown\n"
                + "- 字段：loginUsername（必填）\n"
                + "- 登录按钮(loginButton)\n"
                + "- agreeTermsCheckbox\n"
                + "```");
        long chunkId = insertLinkedChunkViaDoc(docId, imageId);

        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#loginUsername"},
                 "description":"在控件 loginUsername 输入合法值（来源 图#%d）"},
                {"action":"click","target":{"css":"#loginButton"},
                 "description":"点击 登录按钮（来源图#%d）"},
                {"action":"click","target":{"css":"#agreeTermsCheckbox"},
                 "description":"勾选 agreeTermsCheckbox（来源 图#%d）"}
                """.formatted(PAGE, imageId, imageId, imageId)));

        List<WebElementView> rows =
                webElementService.listByProject(projectId, pageKey(PAGE));
        assertEquals(3, rows.size(), "every control named by the cited card enters the library");
        assertTrue(rows.stream().allMatch(row -> row.state() == 0),
                "prototype controls enter as CANDIDATE (state=0), never confirmed");
        for (WebElementView row : rows) {
            assertTrue(row.anchors().stream().allMatch(a ->
                            a.note() != null
                                    && a.note().contains(WebElementPrototypeCandidateLedger.ORIGIN_NOTE)
                                    && a.note().contains("source=prototype")
                                    && a.note().contains("imageId=" + imageId)
                                    && a.note().contains("para=chunk:" + chunkId)),
                    "each anchor carries the picture provenance note");
        }
        WebElementView buttonRow = rows.stream()
                .filter(row -> row.anchors().stream().anyMatch(
                        a -> "css".equals(a.type()) && "#loginButton".equals(a.value())))
                .findFirst().orElseThrow();
        assertEquals("登录按钮", buttonRow.name(), "the human name before the id labels the row");
        assertTrue(buttonRow.anchors().stream().anyMatch(
                        a -> "text".equals(a.type()) && "登录按钮".equals(a.value())),
                "the display name doubles as a text anchor (trial-anchor family)");
    }

    /** The survey idempotency gate: a replay of the same save writes nothing. */
    @Test
    void replayWritesNothingAndConfirmedRowsStayStanding() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "字段：loginUsername（必填）");
        insertLinkedChunkViaDoc(docId, imageId);
        String script = actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#loginUsername"},
                 "description":"输入（来源 图#%d）"}
                """.formatted(PAGE, imageId));

        ledger.recordPrototypeCitations(projectId, script);
        int afterFirst = webElementService.listByProject(projectId, pageKey(PAGE)).size();

        // a human words stands on one row: promote it to confirmed first
        jdbcTemplate.update("UPDATE tp_web_element SET state = 1 WHERE project_id = ?", projectId);
        ledger.recordPrototypeCitations(projectId, script);

        List<WebElementView> rows = webElementService.listByProject(projectId, pageKey(PAGE));
        assertEquals(afterFirst, rows.size(), "replay opens no new rows");
        assertTrue(rows.stream().allMatch(row -> row.state() == 1),
                "confirmed rows are never demoted or re-written by a replay");
    }

    /** Scripts without a picture citation never touch the ledger. */
    @Test
    void uncitedScriptsRegisterNothing() {
        long projectId = createProject();
        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"click","target":{"css":"#plain-anchor"}}
                """.formatted(PAGE)));
        assertTrue(webElementService.listByProject(projectId, null).isEmpty(),
                "no citation means no prototype provenance — the ledger stays untouched");
    }

    /**
     * Fallback door: a step that repeats a linked card's control
     * identifier verbatim but drops the citation token still books the
     * card. Library booking may not hinge on model-side wording — the
     * ablation window proved the optional citation leaves the candidate
     * plane empty even though the digest segment was injected.
     */
    @Test
    void uncitedIdentifierStepsStillBookViaFallbackDoor() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "```markdown\n"
                + "- 字段：fallbackOnlyField（必填）\n```");
        long chunkId = insertLinkedChunkViaDoc(docId, imageId);

        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#fallbackOnlyField"},
                 "description":"在控件 fallbackOnlyField 输入合法值"}
                """.formatted(PAGE)));

        List<WebElementView> rows =
                webElementService.listByProject(projectId, pageKey(PAGE));
        assertEquals(1, rows.size(),
                "identifier repetition books the card without any citation token");
        assertEquals(0, rows.get(0).state(), "fallback bookings stay CANDIDATE rows");
        assertTrue(rows.get(0).anchors().stream().allMatch(a ->
                        a.note() != null
                                && a.note().contains(WebElementPrototypeCandidateLedger.ORIGIN_NOTE)
                                && a.note().contains("source=prototype")
                                && a.note().contains("imageId=" + imageId)
                                && a.note().contains("para=chunk:" + chunkId)),
                "fallback bookings carry the same provenance note as citations");
    }

    /**
     * Discrimination guard: a linked card stands in the project, yet no
     * step repeats one of its identifiers — the fallback must book
     * nothing (a name-free step carries no picture provenance).
     */
    @Test
    void uncitedStepsWithoutCardIdentifiersBookNothing() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "```markdown\n"
                + "- 字段：fallbackOnlyField（必填）\n```");
        insertLinkedChunkViaDoc(docId, imageId);

        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"click","target":{"css":"#unrelatedAnchor"},
                 "description":"点击无关按钮"}
                """.formatted(PAGE)));

        assertTrue(webElementService.listByProject(projectId, null).isEmpty(),
                "no identifier repetition, no citation: the ledger stays untouched");
    }

    /** A citation to a removed/untranscribed asset degrades honestly. */
    @Test
    void staleCitationRegistersNothingWithoutThrowing() {
        long projectId = createProject();
        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#ghost"},
                 "description":"引用已消失的原型图（来源 图#999999999999）"}
                """.formatted(PAGE)));
        assertTrue(webElementService.listByProject(projectId, null).isEmpty(),
                "a stale citation lands nothing and never breaks the save door");
    }

    /** Without a ledger link row the note falls back to the card heading. */
    @Test
    void unlinkedCardFallsBackToHeadingProvenance() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "结算页", "字段：orderNote");
        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#orderNote"},
                 "description":"填写备注（来源 图#%d）"}
                """.formatted(PAGE, imageId)));
        List<WebElementView> rows = webElementService.listByProject(projectId, pageKey(PAGE));
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).anchors().get(0).note().contains("para=heading:结算页"),
                "no chunk link: the anchor heading is the honest para fallback");
    }

    /** Shared chunk planting (the link pair unique index rides the doc). */
    private long insertLinkedChunkViaDoc(long documentId, long imageId) {
        return com.sixbean.testpike.core.support.PrototypeBookingFixtures
                .linkedChunkViaDoc(jdbcTemplate, documentId, imageId);
    }

    /** Requirement planted with an anchors-style source anchor on one chunk. */
    private long insertAnchoredRequirement(long projectId, long chunkId) {
        return com.sixbean.testpike.core.support.PrototypeBookingFixtures
                .anchoredRequirement(jdbcTemplate, projectId, chunkId);
    }

    /**
     * Deterministic booking door: the case's own requirement links book the
     * linked card even when the model echoed neither the citation token nor
     * any control identifier — the candidate plane never hinges on
     * model-side wording (the ablation window proved both wording doors can
     * stay empty while the digest segment was injected fine). Booked rows
     * carry the machine-readable evidence stamp the panel counts.
     */
    @Test
    void requirementLinkedDoorBooksCardWithoutAnyStepEcho() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "```markdown\n"
                + "- 字段：loginUsername（必填）\n"
                + "- 登录按钮(loginButton)\n"
                + "```");
        long chunkId = insertLinkedChunkViaDoc(docId, imageId);
        long requirementId = insertAnchoredRequirement(projectId, chunkId);

        ledger.recordRequirementLinkedCards(projectId, List.of(requirementId), actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"click","target":{"css":"#unrelatedAnchor"},
                 "description":"点击无关按钮"}
                """.formatted(PAGE)));

        List<WebElementView> rows = webElementService.listByProject(projectId, pageKey(PAGE));
        assertEquals(2, rows.size(),
                "both card controls book through the requirement link alone");
        assertTrue(rows.stream().allMatch(row -> row.state() == 0),
                "requirement-door bookings stay CANDIDATE rows");
        List<Map<String, Object>> stamped = jdbcTemplate.queryForList(
                "SELECT evidence->>'source' AS source, evidence->>'imageId' AS image_id,"
                        + " evidence->>'para' AS para FROM tp_web_element WHERE project_id = ?",
                projectId);
        assertEquals(2, stamped.size());
        for (Map<String, Object> stamp : stamped) {
            assertEquals("prototype", stamp.get("source"),
                    "the evidence column carries the machine-readable origin");
            assertEquals(String.valueOf(imageId), stamp.get("image_id"));
            assertEquals("chunk:" + chunkId, stamp.get("para"));
        }

        // replaying the save books nothing new and re-stamps nothing
        int before = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?",
                Integer.class, projectId);
        String updatedGuard = jdbcTemplate.queryForObject(
                "SELECT max(updated_at)::text FROM tp_web_element WHERE project_id = ?",
                String.class, projectId);
        ledger.recordRequirementLinkedCards(projectId, List.of(requirementId), actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"click","target":{"css":"#unrelatedAnchor"},
                 "description":"点击无关按钮"}
                """.formatted(PAGE)));
        assertEquals(before, (int) jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?",
                Integer.class, projectId), "replay opens no rows");
        assertEquals(updatedGuard, jdbcTemplate.queryForObject(
                "SELECT max(updated_at)::text FROM tp_web_element WHERE project_id = ?",
                String.class, projectId), "replay never fakes a changed timestamp");
    }

    /** Cards already booked by the citation doors are not booked twice,
     * and a script without any resolvable goto page books nothing — the
     * door never parks candidates under a guessed page. */
    @Test
    void requirementLinkedDoorSkipsCitedCardsAndNeedsARealPage() {
        long projectId = createProject();
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "字段：loginUsername");
        long chunkId = insertLinkedChunkViaDoc(docId, imageId);
        long requirementId = insertAnchoredRequirement(projectId, chunkId);

        ledger.recordPrototypeCitations(projectId, actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#loginUsername"},
                 "description":"输入（来源 图#%d）"}
                """.formatted(PAGE, imageId)));
        int citedRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?",
                Integer.class, projectId);
        assertTrue(citedRows >= 1, "the citation door books first");

        ledger.recordRequirementLinkedCards(projectId, List.of(requirementId), actionJson("""
                {"action":"goto","target":{"url":"%s"}},
                {"action":"input","target":{"css":"#loginUsername"},
                 "description":"输入（来源 图#%d）"}
                """.formatted(PAGE, imageId)));
        assertEquals(citedRows, (int) jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?",
                Integer.class, projectId),
                "the requirement door never re-books cards the citations booked");

        // no goto anywhere: honest refusal (no rows, no exception)
        long bareProject = createProject();
        long bareDoc = newDocument(bareProject);
        long bareImage = insertDoneImage(bareDoc, "登录页", "字段：bareField");
        long bareChunk = insertLinkedChunkViaDoc(bareDoc, bareImage);
        long bareRequirement = insertAnchoredRequirement(bareProject, bareChunk);
        ledger.recordRequirementLinkedCards(bareProject, List.of(bareRequirement),
                actionJson("{\"action\":\"click\",\"target\":{\"css\":\"#x\"}}"));
        assertTrue(webElementService.listByProject(bareProject, null).isEmpty(),
                "without a resolvable page the door books nothing instead of guessing");
    }
}
