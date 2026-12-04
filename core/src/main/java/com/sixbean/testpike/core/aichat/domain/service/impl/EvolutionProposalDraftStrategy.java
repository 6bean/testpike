package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.component.EvolutionNegativeGate;
import com.sixbean.testpike.core.aichat.domain.component.DraftPayloadReads;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.prompt.api.dto.PromptTemplateItem;
import com.sixbean.testpike.core.prompt.api.dto.PromptTemplateSaveInput;
import com.sixbean.testpike.core.prompt.domain.service.PromptTemplateService;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import com.sixbean.testpike.core.tool.domain.service.ToolService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Landing strategy for self-evolution proposals (AF-i phase 2b-ii): one
 * confirmed card of the EVOLUTION_PROPOSAL kind dispatches onto the SAME
 * chain its human page counterpart uses, per the proposal family — a prompt
 * revision appends a template version through PromptTemplateService.save,
 * a tool definition files a DRAFT tool through ToolService.create (the
 * draft→review→publish gate stays human-owned), and a grounding revision
 * enters the document world through DocumentService.upload (parse + ingest
 * like every other document). The evolution loop is never a bypass (red line
 * 6, no parallel write path per family).
 * <p>Second negative-gate pass: the assembly point already refused forbidden
 * candidates, and the landing re-checks the payload's own surface names
 * before writing. Defense in depth on a fail-closed rule costs one call and
 * closes the hand-inserted-row case (a draft written by SQL or an older
 * deploy cannot smuggle a forbidden surface through the door).
 * <p>Attribution: the owning project comes from the draft's session (read
 * here through the ledger), never from the payload; the confirming human is
 * the author on every produced row — never the model, never a forged id.
 */
@Service
public class EvolutionProposalDraftStrategy implements DraftWriteStrategy {

    private static final Logger log = LoggerFactory.getLogger(EvolutionProposalDraftStrategy.class);

    private final PromptTemplateService promptTemplateService;
    private final ToolService toolService;
    private final DocumentService documentService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public EvolutionProposalDraftStrategy(PromptTemplateService promptTemplateService,
                                          ToolService toolService,
                                          DocumentService documentService,
                                          JdbcTemplate jdbcTemplate) {
        this.promptTemplateService = promptTemplateService;
        this.toolService = toolService;
        this.documentService = documentService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String objectType() {
        return DraftObjectType.EVOLUTION_PROPOSAL.wireName;
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId) {
        long draftId = ((Number) draftRow.get("id")).longValue();
        JsonNode body = parseBody(String.valueOf(draftRow.get("payload_json")));
        String subKind = DraftPayloadReads.text(body, "subKind");
        if (subKind == null || subKind.isBlank()) {
            throw new ServiceException("The evolution proposal carries no proposal type (it must be one of "
                    + "prompt template, tool definition or grounding document), so the confirmed write "
                    + "was refused: enter the proposal type in the chat dock panel, let the assistant "
                    + "regenerate this draft, or create it by hand on the prompt template page",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.evolutionProposalCarriesNo");
        }
        // Re-check the fail-closed negative list at the door itself.
        switch (subKind) {
            case EvolutionProposalServiceImpl.SUBKIND_PROMPT_TPL -> {
                requireAllowed(DraftPayloadReads.text(body, "name"), DraftPayloadReads.text(body, "domain"));
                return landPrompt(draftId, body, operatorId);
            }
            case EvolutionProposalServiceImpl.SUBKIND_TOOL_DEF -> {
                requireAllowed(DraftPayloadReads.text(body, "name"), DraftPayloadReads.text(body, "description"), DraftPayloadReads.text(body, "body"));
                return landTool(draftId, body, operatorId);
            }
            case EvolutionProposalServiceImpl.SUBKIND_GROUNDING -> {
                requireAllowed(DraftPayloadReads.text(body, "filename"));
                return landGrounding(draftId, body, operatorId);
            }
            default -> throw new ServiceException("The evolution proposal type " + subKind
                    + " is unknown (only prompt template, tool definition and grounding document are "
                    + "supported): enter a valid type in the chat dock panel, let the assistant "
                    + "regenerate this draft with it and confirm again", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.evolutionProposalTypeIs", subKind);
        }
    }

    /** Prompt family: append a new template version through the human save chain. */
    private Integer landPrompt(long draftId, JsonNode body, long operatorId) {
        String name = require(DraftPayloadReads.text(body, "name"), "template name");
        String domain = require(DraftPayloadReads.text(body, "domain"), "business domain");
        String content = require(DraftPayloadReads.text(body, "content"), "body text");
        PromptTemplateItem saved = promptTemplateService.save(
                new PromptTemplateSaveInput(name, domain, content, operatorId));
        jdbcTemplate.update("UPDATE tp_ai_chat_draft SET target_id = ?, updated_at = now() "
                + "WHERE id = ?", saved.id(), draftId);
        // The version number is the applied ledger for this family.
        return saved.version();
    }

    /** Tool family: file a DRAFT tool — publishing stays a deliberate human review. */
    private Integer landTool(long draftId, JsonNode body, long operatorId) {
        String name = require(DraftPayloadReads.text(body, "name"), "tool name");
        Long projectId = sessionProjectId(draftId);
        // type=1 DOC (documentation-first onboarding), submitNow=false: the
        // draft→review→publish gate is exactly what the evolution loop must
        // never shortcut, so nothing is submitted for release here.
        var created = toolService.create(operatorId, new ToolCreateInput(
                projectId, name, 1, "自进化提案", // no-cjk-keep: persisted tool category shown on the tool card (business data)
                DraftPayloadReads.text(body, "description"), DraftPayloadReads.text(body, "body"),
                null, null, null, null, null, null, false));
        jdbcTemplate.update("UPDATE tp_ai_chat_draft SET target_id = ?, updated_at = now() "
                + "WHERE id = ?", created.id(), draftId);
        log.info("evolution tool draft landed toolId={} draftId={}", created.id(), draftId);
        return null;
    }

    /** Grounding family: upload through the document chain (parse + ingest). */
    private Integer landGrounding(long draftId, JsonNode body, long operatorId) {
        String filename = require(DraftPayloadReads.text(body, "filename"), "file name");
        String content = require(DraftPayloadReads.text(body, "content"), "body text");
        Long projectId = sessionProjectId(draftId);
        DocumentInfo doc = documentService.upload(operatorId, projectId, filename,
                content.getBytes(StandardCharsets.UTF_8), null);
        jdbcTemplate.update("UPDATE tp_ai_chat_draft SET target_id = ?, updated_at = now() "
                + "WHERE id = ?", doc.id(), draftId);
        return null;
    }

    /** The draft's session project — the only trustworthy attribution source. */
    private Long sessionProjectId(long draftId) {
        return jdbcTemplate.queryForObject("""
                SELECT s.project_id FROM tp_ai_chat_draft d
                JOIN tp_ai_chat_session s ON s.id = d.session_id
                WHERE d.id = ?
                """, Long.class, draftId);
    }

    private void requireAllowed(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                EvolutionNegativeGate.requireAllowed(java.util.List.of(candidate));
            }
        }
    }

    private static String require(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new ServiceException("The evolution proposal is missing the required field " + label
                    + ", so the confirmed write was refused: enter the field in the chat dock panel "
                    + "and let the assistant regenerate this draft",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.evolutionProposalIsMissing", label);
        }
        return value;
    }

    private JsonNode parseBody(String payloadJson) {
        return DraftPayloadReads.parseOrRefuse(objectMapper, payloadJson, "The evolution proposal payload could not be parsed, so the confirmed write was refused: "
                    + "generate a fresh draft in the chat dock panel and retry");
    }

}
