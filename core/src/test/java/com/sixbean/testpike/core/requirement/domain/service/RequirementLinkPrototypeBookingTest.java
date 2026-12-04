package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.api.dto.CaseStepInput;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.requirement.api.dto.RequirementLinkResult;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.support.PrototypeBookingFixtures;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Link-time re-fire of the requirement-linked prototype booking door.
 *
 * <p>The generation chain saves the case script BEFORE it links the case to
 * its requirement, so the save-door read of tp_case_requirement is empty at
 * booking time and the prototype candidate plane stays at zero even when the
 * picture was transcribed, linked and injected fine (the ablation C window
 * booked exactly this: six injections, six link rows, four goto pages,
 * nineteen citation tokens — zero candidates). The link door therefore books
 * the same cards when the link row lands; this test pins that ordering gap
 * closed: no rows before the link, rows stamped source=prototype right
 * after, and a replayed link books nothing new.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=false")
class RequirementLinkPrototypeBookingTest {

    private static final String PAGE = "http://127.0.0.1:5199/genabl-C/login";

    /** Fixture bookkeeping: every case/script created by a test method. */
    private final List<long[]> plantedCaseScriptRows = new ArrayList<>();
    private final List<Long> plantedProjectIds = new ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RequirementService requirementService;
    @Autowired
    private CaseService caseService;
    @Autowired
    private ProjectService projectService;

    @AfterEach
    void cleanUp() {
        for (long[] pair : plantedCaseScriptRows) {
            jdbcTemplate.update("DELETE FROM tp_script WHERE case_id = ?", pair[1]);
            jdbcTemplate.update("DELETE FROM tp_case_requirement WHERE case_id = ?", pair[1]);
            jdbcTemplate.update("DELETE FROM tp_case_step WHERE case_id = ?", pair[1]);
            jdbcTemplate.update("DELETE FROM tp_test_case WHERE id = ?", pair[1]);
        }
        plantedCaseScriptRows.clear();
        for (long projectId : plantedProjectIds) {
            PrototypeBookingFixtures.sweepDocuments(jdbcTemplate, projectId);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_web_element WHERE project_id = ?", projectId);
        }
        SharedDbFixtureSweep.byProjectList(jdbcTemplate, plantedProjectIds);
        plantedProjectIds.clear();
    }

    @Test
    void linkingAfterSaveBooksPrototypeCandidatesOnce() {
        long projectId = createProject();
        // [requirementId, imageId] planted through the shared fixture doors.
        long[] planted = plantLinkedCard(projectId);
        long requirementId = planted[0];
        long imageId = planted[1];
        long caseId = createCaseAndTrack(projectId);
        // The generation persistence shape: the script row already exists,
        // the case<->requirement link does not — the save door saw no links.
        insertScript(caseId, """
                {"version":"v2","steps":[
                  {"action":"goto","target":{"url":"%s"}},
                  {"action":"input","target":{"css":"#loginUsername"},
                   "description":"输入合法账号"},
                  {"action":"click","target":{"css":"#loginButton"},
                   "description":"提交登录"}]}
                """.formatted(PAGE));
        assertEquals(0, prototypeRows(projectId),
                "a saved script without requirement links books nothing");

        RequirementLinkResult result =
                requirementService.linkCases(1L, requirementId, List.of(caseId));
        assertEquals(1, result.linkedCount(), "the link row lands");
        int rows = prototypeRows(projectId);
        assertTrue(rows >= 1,
                "the link door books the card controls as candidates, rows=" + rows);
        int stamped = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?"
                        + " AND evidence->>'source' = 'prototype'"
                        + " AND evidence->>'imageId' = ? AND state = 0",
                Integer.class, projectId, String.valueOf(imageId));
        assertTrue(stamped >= 1,
                "link-door rows carry the machine-readable prototype origin");

        // Re-linking is a no-op: no new link row, so no second booking pass.
        requirementService.linkCases(1L, requirementId, List.of(caseId));
        assertEquals(rows, prototypeRows(projectId),
                "a replayed link never re-books or bumps rows");
    }

    /**
     * Production-shape companion: the generated chain writes the goto url at
     * the step level as an environment placeholder without an http(s)
     * scheme, the shape the ablation C window booked (six link rows, zero
     * candidates). The booking door must still attribute deterministically:
     * the verbatim template text becomes the page key, so the picture
     * controls land as prototype-sourced candidates instead of idling.
     */
    @Test
    void templatedEnvGotoBooksPrototypeCandidatesUnderVerbatimPage() {
        long projectId = createProject();
        long[] planted = plantLinkedCard(projectId);
        long requirementId = planted[0];
        long imageId = planted[1];
        long caseId = createCaseAndTrack(projectId);
        insertScript(caseId, """
                {"version":"v2","steps":[
                  {"action":"goto","url":"{{ENV:BASE_URL}}/genabl-C/orders"},
                  {"action":"input","target":{"css":"#loginUsername"},
                   "description":"输入合法账号"},
                  {"action":"click","target":{"css":"#loginButton"},
                   "description":"提交登录"}]}
                """);
        assertEquals(0, prototypeRows(projectId),
                "a saved script without requirement links books nothing");

        requirementService.linkCases(1L, requirementId, List.of(caseId));
        int rows = prototypeRows(projectId);
        assertTrue(rows >= 1,
                "the templated goto page still books the card controls, rows=" + rows);
        int stamped = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?"
                        + " AND evidence->>'source' = 'prototype'"
                        + " AND evidence->>'imageId' = ? AND state = 0",
                Integer.class, projectId, String.valueOf(imageId));
        assertTrue(stamped >= 1,
                "template-attributed rows carry the prototype origin stamp");
        int underTemplate = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?"
                        + " AND page_key = ?",
                Integer.class, projectId, "{{ENV:BASE_URL}}/genabl-C/orders");
        assertTrue(underTemplate >= 1,
                "the verbatim template text is the deterministic page key");
    }

    private int prototypeRows(long projectId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_web_element WHERE project_id = ?"
                        + " AND evidence->>'source' = 'prototype'",
                Integer.class, projectId);
        return count == null ? 0 : count;
    }

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        long id = ProjectFixtureRig.create(jdbcTemplate, projectService, 1L,
                plantedProjectIds, "关联补登项目" + code, code);
        return id;
    }

    private long newDocument(long projectId) {
        return PrototypeBookingFixtures.newDocument(jdbcTemplate, projectId, "关联补登文档");
    }

    private long insertDoneImage(long documentId, String heading, String summary) {
        return PrototypeBookingFixtures.doneImage(jdbcTemplate, documentId, heading, summary);
    }

    private long insertLinkedChunkViaDoc(long documentId, long imageId) {
        return PrototypeBookingFixtures.linkedChunkViaDoc(jdbcTemplate, documentId, imageId);
    }

    private long insertAnchoredRequirement(long projectId, long chunkId) {
        return PrototypeBookingFixtures.anchoredRequirement(jdbcTemplate, projectId, chunkId);
    }

    /** Plants one transcribed card linked on a chunk anchored by a new
     * requirement; returns {requirementId, imageId}. */
    private long[] plantLinkedCard(long projectId) {
        long docId = newDocument(projectId);
        long imageId = insertDoneImage(docId, "登录页", "```markdown\n"
                + "- 字段：loginUsername（必填）\n"
                + "- 登录按钮(loginButton)\n"
                + "```");
        long chunkId = insertLinkedChunkViaDoc(docId, imageId);
        long requirementId = insertAnchoredRequirement(projectId, chunkId);
        return new long[]{requirementId, imageId};
    }

    private long createCase(long projectId) {
        CaseCreateInput input = new CaseCreateInput(projectId,
                "关联补登用例" + UUID.randomUUID().toString().substring(0, 6),
                "打开系统登录页", "登录成功进入首页",
                1, 2, "web", 1, null, 1, null,
                List.of(new CaseStepInput(1, "输入账号密码", 0)));
        return caseService.create(1L, input).id();
    }

    /** Registers the created case for teardown together with its script row. */
    private long createCaseAndTrack(long projectId) {
        long caseId = createCase(projectId);
        plantedCaseScriptRows.add(new long[]{projectId, caseId});
        return caseId;
    }

    private void insertScript(long caseId, String actionJson) {
        jdbcTemplate.update(
                "INSERT INTO tp_script (case_id, schema_version, action_json, status,"
                        + " generated_by, version) VALUES (?, 'v2', ?::jsonb, 1, 1, 1)",
                caseId, actionJson);
    }
}
