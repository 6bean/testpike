package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.component.DraftPayloadReads;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import com.sixbean.testpike.core.script.api.dto.ScriptInfo;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Script reference-replacement landing strategy behind the generic draft
 * door (WE-S6 census migration, piece 3b): a confirmed card lifts the
 * script one new version through {@code ScriptService.saveRepaired} — the
 * SAME landing chain the repair card uses, so the version line snapshot,
 * the static validation refusal semantics ("invalid payload = original
 * script untouched") and the review state machine neutrality all stay
 * single-sourced (R40). No second write path exists for this kind.
 * <p>Owns the kind-specific gates: the element must still live in the page
 * element library (a retired or stale anchor would ship a script whose
 * reference resolves to nothing), and the optimistic script-version anchor
 * card's own pre-replacement payload is what an operator replays to roll
 * the script back per case — same door, no privileged reverse path.
 */
@Service
public class WebElementScriptRefDraftStrategy implements DraftWriteStrategy {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ScriptService scriptService;
    private final NamedParameterJdbcTemplate jdbc;

    public WebElementScriptRefDraftStrategy(ScriptService scriptService,
                                            NamedParameterJdbcTemplate jdbc) {
        this.scriptService = scriptService;
        this.jdbc = jdbc;
    }

    @Override
    public String objectType() {
        return DraftObjectType.WEB_ELEMENT_SCRIPT_REF.wireName;
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId) {
        return land(draftRow, operatorId, null);
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId, String selectedAction) {
        Object caseAnchor = draftRow.get("target_id");
        Object projectAnchor = draftRow.get("project_id");
        if (caseAnchor == null || projectAnchor == null) {
            throw new ServiceException("This reference replacement draft names no target case or project, so the confirmed "
                    + "landing was refused: open the web element page, pick the element row and click \"Batch Replace References\" to re-run the census",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.referenceReplacementDraftNames");
        }
        long caseId = ((Number) caseAnchor).longValue();
        long projectId = ((Number) projectAnchor).longValue();
        JsonNode body = DraftPayloadReads.parseOrRefuse(MAPPER,
                String.valueOf(draftRow.get("payload_json")),
                "The page element reference replacement draft could not be parsed, so the confirmed landing was refused: "
                        + "click \"Batch Replace References\" on the web element page to re-run the census");
        String actionJson = body.path("actionJson").asText("");
        String elementName = body.path("elementName").asText("");
        if (actionJson.isBlank() || elementName.isBlank()) {
            throw new ServiceException("This reference replacement draft carries no replacement script (actionJson is blank) "
                    + "or element name (elementName is blank), so the confirmed landing was refused: open the web "
                    + "element page, pick the element row and click \"Batch Replace References\" to re-run the census",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.referenceReplacementDraftCarries");
        }
        Integer live = jdbc.queryForObject("""
                SELECT count(*) FROM tp_web_element
                WHERE project_id = :projectId AND name = :name AND state IN (0, 1)
                """, new MapSqlParameterSource()
                .addValue("projectId", projectId).addValue("name", elementName),
                Integer.class);
        if (live == null || live == 0) {
            throw new ServiceException("The page element \"" + elementName
                    + "\" is retired or missing, so this reference replacement was not written: search the element by "
                    + "name on the web element page and re-enable it, or click \"Batch Replace References\" to re-run the census",
                    BizErrorCode.FORBIDDEN).withMessageKey("aichat.draft.pageElementIsRetired", elementName);
        }
        ScriptInfo current = scriptService.getByCaseId(caseId);
        if (current == null) {
            throw new ServiceException("The target case has no script yet, so this reference replacement draft cannot land: "
                    + "open the case in the test case list, click \"Generate Script\" in its detail script section, then come back to confirm this draft",
                    BizErrorCode.NOT_FOUND).withMessageKey("aichat.draft.targetCaseHasNo");
        }
        int baseVersion = body.path("baseScriptVersion").asInt(-1);
        if (current.version() != baseVersion
                && !DraftWriteStrategy.ACTION_FORCE.equals(selectedAction)) {
            throw new ServiceException("The script was modified by someone else (draft anchored on version " + baseVersion
                    + ", live version " + current.version() + "), so this reference replacement was not written: "
                    + "re-run the census from the web element page for a fresh draft, or choose keep-this-replacement on the draft card to land it directly",
                    BizErrorCode.VERSION_CONFLICT).withMessageKey("aichat.draft.scriptWasModifiedBy", baseVersion, current.version());
        }
        ScriptInfo saved = scriptService.saveRepaired(caseId,
                body.path("schemaVersion").asText("v2"), actionJson);
        return saved.version();
    }
}
