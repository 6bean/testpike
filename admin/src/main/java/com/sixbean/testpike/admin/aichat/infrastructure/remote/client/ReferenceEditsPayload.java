package com.sixbean.testpike.admin.aichat.infrastructure.remote.client;

import java.util.List;

/**
 * Wire body of the card-side reference-edit door (mirrors the core
 * ReferenceEditsRequest): stored autoRefs entry ids to revoke plus raw-token →
 * canonical-form choices taken from the draft's candidate snapshot. Validity
 * belongs to the server snapshot — core refuses an id or form it never offered
 * and no-ops an empty edit; nothing here re-checks it (single-source rule).
 */
public record ReferenceEditsPayload(List<String> revokedRefIds,
                                    List<com.sixbean.testpike.admin.aichat.api.dto.ReferenceConfirmationForm> confirmations) {
}
