package com.sixbean.testpike.core.session.api.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Ledger view row for one login state. Carries metadata only — the vault value
 * never appears here (no plaintext, no cipher, no mask of it); consumption
 * resolves through SessionStateSupport on the server side.
 */
public record LoginStateInfo(
        Long id,
        Long projectId,
        String stateName,
        String roleScope,
        String accountLabel,
        String kind,
        Long credentialId,
        String credKey,
        String stateObjectKey,
        List<String> scopeOrigins,
        Integer sourceKind,
        LocalDateTime expiresAt,
        LocalDateTime lastVerifiedAt,
        Integer status,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<ExtraAuthRef> extraAuthRefs,
        Integer keepaliveEnabled,
        String keepaliveUrl,
        Integer keepaliveIntervalMinutes,
        LocalDateTime lastKeepaliveAt,
        String lastKeepaliveVerdict,
        Integer keepaliveFailStreak,
        String keepaliveStopReason,
        String keepaliveMethod,
        String keepaliveBodyTemplate,
        String keepaliveExpiryRule,
        // Server-computed four-state light (ExpiryState name): the single
        // classification every surface reads, so no page re-derives it with a
        // lead window of its own.
        String expiryState) {
}
