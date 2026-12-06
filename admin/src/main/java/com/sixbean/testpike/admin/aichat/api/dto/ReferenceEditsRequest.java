package com.sixbean.testpike.admin.aichat.api.dto;

import java.util.List;

/**
 * Body of PATCH /api/v1/ai/chat/drafts/{id}/reference-edits: which
 * auto-completed reference entries the human revokes (stored autoRefs ids)
 * and which ambiguous tokens the human resolves to a canonical form (each
 * choice is the raw token plus one form offered in the draft's candidate
 * snapshot). The snapshot, not this request, owns validity — core refuses an
 * id or a form it never offered.
 */
public record ReferenceEditsRequest(List<String> revokedRefIds,
                                    List<ReferenceConfirmationForm> confirmations) {
}
