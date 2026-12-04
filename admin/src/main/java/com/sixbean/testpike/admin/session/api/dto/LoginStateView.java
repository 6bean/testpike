package com.sixbean.testpike.admin.session.api.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Admin mirror of the core ledger row (LoginStateInfo, same field names so the
 * RestClient bridge maps directly). Metadata only — the vault value never
 * appears here by construction: the ledger view has no secret component at all
 * (structural gate in LoginStateBridgeTest), consumption resolves server-side.
 */
public record LoginStateView(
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
        // Server-computed four-state light (ExpiryState name), carried straight
        // through the bridge so the page never re-derives it.
        String expiryState) {
}
