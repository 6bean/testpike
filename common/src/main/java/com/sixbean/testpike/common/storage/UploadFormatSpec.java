package com.sixbean.testpike.common.storage;

import java.util.Map;
import java.util.Set;

/**
 * Immutable format contract of one upload channel: accepted extensions, the
 * extension-to-mime table used by runtime validation (empty when the channel
 * has no mime mapping need), the magic-byte mime families a genuine file must
 * match (empty when content sniffing is not performed for this channel), plus
 * anchors naming where the size limit and the rejection wording live.
 * Anchors are class/member references, not invented config keys — the ledger
 * must never claim a key that does not exist.
 */
public record UploadFormatSpec(
        UploadChannel channel,
        Set<String> extensions,
        Map<String, String> extensionToMime,
        Set<String> magicMimes,
        String sizeLimitAnchor,
        String messageAnchor,
        String acceptHint) {
}
