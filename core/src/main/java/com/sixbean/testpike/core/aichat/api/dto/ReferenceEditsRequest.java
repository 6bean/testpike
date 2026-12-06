package com.sixbean.testpike.core.aichat.api.dto;

import java.util.List;

/**
 * Body of the card-side reference-edit door (PATCH
 * /internal/ai-chat/drafts/{id}/reference-edits): the autoRefs entry ids the
 * human revokes and the raw-token → canonical-form choices the human confirms
 * from the draft's refCandidates snapshot. Ids and forms are checked against
 * the server-side snapshot single-sourced in DraftConfirmationService — an
 * unknown id or an unoffered form refuses the whole edit without writing, and
 * an empty edit is a no-op (R28).
 */
public record ReferenceEditsRequest(List<String> revokedRefIds,
                                    List<ReferenceConfirmationForm> confirmations) {
}
