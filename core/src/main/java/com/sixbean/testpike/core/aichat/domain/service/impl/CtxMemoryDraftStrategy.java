package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Distilled project-memory landing strategy behind the generic draft door
 * (AP batch , the confirmation gate re-opened by the user's
 * re-ruling).
 * <p>The system-origin twin of the dialog kinds: the ledger row carries no
 * chat session, so the owning project comes from the row's own project
 * anchor (already guarded by the door's system branch — login, anchor
 * existence, membership, memory permission key), never from the payload.
 * <p>Landing is a promotion, not a write: distillation inserted the entry
 * awaiting confirmation ({@code tp_ai_ctx_memory.inject_status = 2}, never
 * injected), and the confirmed human flips exactly that row to active (1),
 * which is when — and only when — it becomes assembly-injectable. The
 * conditional UPDATE doubles as the optimistic anchor: a row already
 * promoted, disabled or removed by another hand never matches, and the
 * refusal keeps the draft pending instead of half-applying (same posture as
 * the version-anchored kinds). One injection chain, no second write path.
 */
@Service
public class CtxMemoryDraftStrategy implements DraftWriteStrategy {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final NamedParameterJdbcTemplate named;

    public CtxMemoryDraftStrategy(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    @Override
    public String objectType() {
        return DraftObjectType.CTX_MEMORY.wireName;
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId) {
        Object anchor = draftRow.get("project_id");
        if (anchor == null) {
            // Defence in depth behind the door's anchor guard: an unanchored
            // row must never reach a project-scoped write.
            throw new ServiceException("This draft carries no owning project (the draft row has an empty project anchor), "
                    + "so the confirmed write was refused: switch the project in the top bar project picker, then "
                    + "enter a fresh request in the chat dock panel -- this card needs no further confirmation",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.draftCarriesNoOwning");
        }
        long projectId = ((Number) anchor).longValue();
        String content = payloadContent(draftRow.get("payload_json"));
        int promoted = named.update("""
                UPDATE tp_ai_ctx_memory
                SET inject_status = 1, updated_at = now()
                WHERE project_id = :projectId AND content = :content AND inject_status = 2
                """, new MapSqlParameterSource()
                .addValue("projectId", projectId)
                .addValue("content", content));
        if (promoted == 0) {
            throw new ServiceException("This memory item no longer exists or its state has changed (it is no longer pending "
                    + "adoption), so the confirmation wrote nothing: check its current state on the project memory "
                    + "tab of the skill management menu, or enter a fresh distillation request in the chat dock panel",
                    BizErrorCode.NOT_FOUND).withMessageKey("aichat.draft.memoryItemNoLonger");
        }
        // tp_ai_ctx_memory has no version ledger (same null shape as the
        // in-place kinds); the promoted row is the object the human confirmed.
        return null;
    }

    /** The distilled text the card was emitted with (payload contract {content}). */
    private String payloadContent(Object payloadJson) {
        String raw = payloadJson == null ? "" : String.valueOf(payloadJson);
        try {
            JsonNode body = MAPPER.readTree(raw);
            String content = body.path("content").asText("");
            if (content.isBlank()) {
                throw new ServiceException("This memory draft carries no item body (the payload content is empty), so the "
                        + "confirmed write was refused: enter a fresh distillation request in the chat dock panel so "
                        + "the assistant emits a memory proposal that includes the body",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.memoryDraftCarriesNo");
            }
            return content;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("This memory draft payload is not valid JSON or carries no content field, so the "
                    + "confirmed write was refused: stop confirming this card, switch the project in the top bar "
                    + "project picker and enter a fresh distillation request in the chat dock panel",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.memoryDraftPayloadIs");
        }
    }
}
