package com.sixbean.testpike.core.cases.domain.component;

/**
 * One automatic reference decoration decided by
 * {@link PlainReferenceAutoAssembler}. Offsets are coordinates in the
 * ORIGINAL text, so hits never shift each other and any single hit can be
 * reverted without recomputing the others (false-hit undo contract).
 *
 * @param id           stable hit id (family:key@start), used by the revert path
 * @param family       reference namespace family (ENV / DATA / CRED)
 * @param canonicalKey key spelling taken from the project catalog
 * @param rawToken     token text exactly as it appeared (audit + revert shape)
 * @param start        start offset in the original text (inclusive)
 * @param end          end offset in the original text (exclusive)
 * @param canonical    replacement span, e.g. {@code {{ENV:timeout}}}
 */
public record ReferenceAssemblyHit(
        String id,
        String family,
        String canonicalKey,
        String rawToken,
        int start,
        int end,
        String canonical) {
}
