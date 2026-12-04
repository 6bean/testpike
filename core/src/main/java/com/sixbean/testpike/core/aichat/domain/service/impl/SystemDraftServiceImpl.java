package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.api.dto.SystemDraftInput;
import com.sixbean.testpike.core.aichat.api.dto.SystemDraftMintInput;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.component.DraftSeqAllocator;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Ledger door for system-origin proposals (AP batch , first and
 * only consumer = the distilled project-memory channel).
 * <p>Guards before anything becomes confirmable, all fail-closed with plain
 * human-readable refusals:
 * <ul>
 * <li>a real project anchor (an unanchored row would die at the door's
 * system branch — refuse at posting instead of leaving a dead card);</li>
 * <li>a kind registered for landing (mirrors the door's dispatch table:
 * collecting the same {@link DraftWriteStrategy} beans, so a proposal
 * without a write strategy can never be filed as "pending");</li>
 * <li>non-blank entry text.</li>
 * </ul>
 * <p>The write is a pure ledger insert: session_id/message_id stay NULL
 * (relaxed in V363), project_id carries the anchor, status starts pending.
 * Promotion itself stays exclusively behind the human confirmation door —
 * posting an entry never injects it.
 */
@Service
public class SystemDraftServiceImpl implements SystemDraftService {

    /** Card summary ceiling (same posture as the frame-ledger projection). */
    private static final int SUMMARY_MAX_CHARS = 500;

    /** Draft ledger state that already landed (1=pending 2=applied 3=voided,
     *  transitions guarded service-side per the K8 convention of V302). */
    private static final int DRAFT_STATUS_APPLIED = 2;

    private final NamedParameterJdbcTemplate named;
    private final ProjectService projectService;
    private final ObjectMapper objectMapper;
    private final DraftSeqAllocator draftSeqAllocator;
    private final Set<String> landableKinds;

    public SystemDraftServiceImpl(NamedParameterJdbcTemplate named,
                                  ProjectService projectService,
                                  ObjectMapper objectMapper,
                                  DraftSeqAllocator draftSeqAllocator,
                                  List<DraftWriteStrategy> writeStrategies) {
        this.named = named;
        this.projectService = projectService;
        this.objectMapper = objectMapper;
        this.draftSeqAllocator = draftSeqAllocator;
        this.landableKinds = new HashSet<>();
        for (DraftWriteStrategy strategy : writeStrategies) {
            this.landableKinds.add(strategy.objectType());
        }
    }

    @Override
    public long postSystemDraft(SystemDraftInput input) {
        if (input == null || input.projectId() == null
                || !projectService.exists(input.projectId())) {
            throw new ServiceException("This system draft has no valid project anchor, so it"
                    + " was not registered. Drafts raised from a page carry the project chosen"
                    + " in the header selector automatically; if no project is shown there,"
                    + " select one first and retry. For API integrations, pass a valid"
                    + " projectId (example: projectId=1 pointing to an existing project) and"
                    + " retry.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftHasNo");
        }
        String objectType = input.objectType() == null ? "" : input.objectType().trim();
        if (DraftObjectType.resolveOrDefault(objectType).isEmpty()
                || !landableKinds.contains(objectType)) {
            throw new ServiceException("This system draft kind cannot be applied yet"
                    + " (object_type=" + objectType + "). It was not registered. Fix: set"
                    + " object_type to one of the supported kinds below and retry (the draft card in AI chat)."
                    + " Supported now: " + String.join(" / ", new TreeSet<>(landableKinds)),
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftKindCannot", objectType, String.join(" / ", new TreeSet<>(landableKinds)));
        }
        String content = input.content() == null ? "" : input.content().trim();
        if (content.isEmpty()) {
            throw new ServiceException("This system draft has no entry text, so it was not"
                    + " registered. The entry text comes from the draft content generated in"
                    + " the conversation; if it is empty, add your request and run a new"
                    + " generation in the chat (reopen the original conversation from"
                    + " History, or click New chat). For API integrations, pass a non-empty"
                    + " content and retry (the AI chat page).",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftHasNo2");
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("content", content);
        payload.put("sourceRef", input.sourceRef() == null ? "[]" : input.sourceRef());
        String summary = content.substring(0, Math.min(content.length(), SUMMARY_MAX_CHARS));
        return insertDraft(input.projectId(), objectType, input.targetId(), summary,
                payload.toString());
    }

    @Override
    public long postStructuredDraft(Long projectId, String objectType, String summary,
                                    String payloadJson, Long targetId) {
        if (projectId == null || !projectService.exists(projectId)) {
            throw new ServiceException("This system draft has no valid project anchor, so it"
                    + " was not registered. Drafts raised from a page carry the project chosen"
                    + " in the header selector automatically; if no project is shown there,"
                    + " select one first and retry. For API integrations, pass a valid"
                    + " projectId (example: projectId=1 pointing to an existing project) and"
                    + " retry.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftHasNo");
        }
        String kind = objectType == null ? "" : objectType.trim();
        if (DraftObjectType.resolveOrDefault(kind).isEmpty()
                || !landableKinds.contains(kind)) {
            throw new ServiceException("This system draft kind cannot be applied yet"
                    + " (object_type=" + kind + "). It was not registered. Fix: set"
                    + " object_type to one of the supported kinds below and retry (the draft card in AI chat)."
                    + " Supported now: " + String.join(" / ", new TreeSet<>(landableKinds)),
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftKindCannot", kind, String.join(" / ", new TreeSet<>(landableKinds)));
        }
        if (summary == null || summary.isBlank() || payloadJson == null
                || payloadJson.isBlank()) {
            throw new ServiceException("This system draft is missing its card summary or"
                    + " proposal payload, so it was not registered. Both are assembled by the"
                    + " system at registration time; a missing one aborts. Run a new"
                    + " generation in the chat (reopen the original conversation from"
                    + " History, or click New chat). For API integrations, pass a non-empty"
                    + " summary and payloadJson and retry (the AI chat page).",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.systemDraftIsMissing");
        }
        return insertDraft(projectId, kind, targetId, summary, payloadJson);
    }

    /** The one ledger insert every system-origin shape shares (R40). */
    private long insertDraft(long projectId, String objectType, Long targetId,
                             String summary, String payloadJson) {
        Long draftId = named.queryForObject("""
                INSERT INTO tp_ai_chat_draft
                    (session_id, message_id, project_id, object_type, target_id, schema_version,
                     summary, payload_json, status, seq)
                VALUES (NULL, NULL, :projectId, :objectType, :targetId, '1',
                        :summary, CAST(:payloadJson AS jsonb), 1, :seq)
                RETURNING id
                """, new MapSqlParameterSource()
                .addValue("projectId", projectId)
                .addValue("objectType", objectType)
                .addValue("targetId", targetId)
                .addValue("seq", draftSeqAllocator.nextSeq(targetId))
                .addValue("summary", summary)
                .addValue("payloadJson", payloadJson), Long.class);
        if (draftId == null) {
            throw new ServiceException("Registering the system draft failed (the ledger"
                    + " returned no id). This is a system-side failure, unrelated to your"
                    + " input; retry once. If it still fails, try again later and follow up"
                    + " in the original conversation under History to check the result; for"
                    + " persistent failures, contact an administrator to investigate.",
                    BizErrorCode.RESOURCE_CONFLICT).withMessageKey("aichat.draft.registeringTheSystemDraft");
        }
        return draftId;
    }

    @Override
    public long mintLinkageDraft(SystemDraftMintInput input) {
        if (input == null || input.impactId() == null || input.projectId() == null
                || input.targetId() == null || !projectService.exists(input.projectId())) {
            throw new ServiceException("This linkage draft has no valid project or case"
                    + " anchor, so it was not registered. The target of this impact item may"
                    + " have been deleted; reopen the target page from the Uncommitted"
                    + " changes panel to confirm it still exists, and if it is gone,"
                    + " recreate the target before relinking. Page-initiated drafts carry"
                    + " the header-selected project automatically.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.linkageDraftHasNo");
        }
        String objectType = input.objectType() == null ? "" : input.objectType().trim();
        if (DraftObjectType.resolveOrDefault(objectType).isEmpty()
                || !landableKinds.contains(objectType)) {
            throw new ServiceException("This linkage draft kind cannot be applied yet"
                    + " (object_type=" + objectType + "). It was not registered. Fix: set"
                    + " object_type to one of the supported kinds below and retry (the draft card in AI chat)."
                    + " Supported now: " + String.join(" / ", new TreeSet<>(landableKinds)),
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.linkageDraftKindCannot", objectType, String.join(" / ", new TreeSet<>(landableKinds)));
        }
        if (input.payloadJson() == null || input.payloadJson().isBlank()) {
            throw new ServiceException("This linkage draft has no proposal payload, so it"
                    + " was not registered. The payload is assembled by the system alongside"
                    + " the linkage change; a missing one aborts. Re-trigger the linkage for"
                    + " this impact item in the Uncommitted changes panel. For API"
                    + " integrations, pass a non-empty payloadJson and retry.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.linkageDraftHasNo2");
        }
        String summary = clampSummary(input.summary());
        MapSqlParameterSource keyed = new MapSqlParameterSource("impactId",
                String.valueOf(input.impactId()));
        List<Map<String, Object>> cards = named.queryForList(
                "SELECT id, status FROM tp_ai_chat_draft"
                        + " WHERE context_json->>'linkageImpactId' = :impactId", keyed);
        if (!cards.isEmpty()) {
            Map<String, Object> card = cards.get(0);
            long cardId = ((Number) card.get("id")).longValue();
            int status = ((Number) card.get("status")).intValue();
            if (status == DRAFT_STATUS_APPLIED) {
                // a landed card records what the human already accepted;
                // re-arming it would rewrite history under the operator's feet
                return cardId;
            }
            // An identical replay must be a true no-op: rewriting the row
            // would stamp updated_at and fake a change the operator never
            // made, so the guard only lets a differing payload/version/state
            // through (jsonb equality compares semantics, not formatting).
            named.update("""
                    UPDATE tp_ai_chat_draft
                       SET base_version = :baseVersion, schema_version = :schemaVersion,
                           model_name = :modelName, summary = :summary,
                           payload_json = CAST(:payloadJson AS jsonb),
                           status = 1, updated_at = now()
                     WHERE id = :id
                       AND (base_version IS DISTINCT FROM :baseVersion
                            OR schema_version IS DISTINCT FROM :schemaVersion
                            OR model_name IS DISTINCT FROM :modelName
                            OR summary IS DISTINCT FROM :summary
                            OR status <> 1
                            OR payload_json::jsonb <> CAST(:payloadJson AS jsonb))
                    """, keyed.addValue("id", cardId)
                    .addValue("baseVersion", input.baseVersion())
                    .addValue("schemaVersion", input.schemaVersion())
                    .addValue("modelName", input.modelName())
                    .addValue("summary", summary)
                    .addValue("payloadJson", input.payloadJson()));
            return cardId;
        }
        Long draftId = named.queryForObject("""
                INSERT INTO tp_ai_chat_draft
                    (session_id, message_id, project_id, object_type, target_id, base_version,
                     schema_version, model_name, summary, payload_json, status, seq, context_json)
                VALUES (NULL, NULL, :projectId, :objectType, :targetId, :baseVersion,
                        :schemaVersion, :modelName, :summary, CAST(:payloadJson AS jsonb),
                        1, :seq, CAST(:contextJson AS jsonb))
                RETURNING id
                """, new MapSqlParameterSource()
                .addValue("projectId", input.projectId())
                .addValue("objectType", objectType)
                .addValue("targetId", input.targetId())
                .addValue("baseVersion", input.baseVersion())
                .addValue("schemaVersion", input.schemaVersion())
                .addValue("modelName", input.modelName())
                .addValue("summary", summary)
                .addValue("payloadJson", input.payloadJson())
                .addValue("seq", draftSeqAllocator.nextSeq(input.targetId()))
                .addValue("contextJson",
                        "{\"linkageImpactId\": " + input.impactId() + "}"), Long.class);
        if (draftId == null) {
            throw new ServiceException("Registering the linkage draft failed (the ledger"
                    + " returned no id). This is a system-side failure, unrelated to your"
                    + " input; retry this impact item in the Uncommitted changes panel."
                    + " If it still fails, try again later; for persistent failures,"
                    + " contact an administrator to investigate.",
                    BizErrorCode.RESOURCE_CONFLICT).withMessageKey("aichat.draft.registeringTheLinkageDraft");
        }
        return draftId;
    }

    private static String clampSummary(String raw) {
        String content = raw == null ? "" : raw.trim();
        if (content.isEmpty()) {
            throw new ServiceException("This linkage draft has no summary text, so it was"
                    + " not registered. The summary is trimmed from the change content by"
                    + " the system; an empty summary aborts registration. Re-trigger the"
                    + " linkage for this impact item in the Uncommitted changes panel, or"
                    + " add text to the change description and regenerate. For API"
                    + " integrations, pass a non-empty summary and retry.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.linkageDraftHasNo3");
        }
        return content.substring(0, Math.min(content.length(), SUMMARY_MAX_CHARS));
    }
}
