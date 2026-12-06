package com.sixbean.testpike.core.cases.domain.component;

import java.util.List;

/**
 * Ambiguous plain-language token: the project catalog answers it with more
 * than one legal canonical form, so the assembler never guesses. Consumers
 * surface candidates on the AI draft card for a one-click pick (the write
 * confirmation gate stays in place); until a human picks, the token remains
 * bare in the text.
 *
 * @param rawToken     token text as it appeared
 * @param start        start offset in the original text (inclusive)
 * @param end          end offset in the original text (exclusive)
 * @param proposalForms distinct canonical forms, sorted for deterministic
 *                      rendering, e.g. ["{{CRED:password}}", "{{DATA:password}}"]
 */
public record ReferenceAssemblyCandidate(
        String rawToken,
        int start,
        int end,
        List<String> proposalForms) {
}
