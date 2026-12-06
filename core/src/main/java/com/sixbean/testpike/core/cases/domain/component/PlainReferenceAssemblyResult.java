package com.sixbean.testpike.core.cases.domain.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Outcome of one auto-assembly pass over a text.
 *
 * @param originalText  text before decoration (kept for audit and revert)
 * @param assembledText text after applying all hits in offset order
 * @param hits          auto-decorated unique matches (each individually revocable)
 * @param candidates    ambiguous matches that need a one-click draft pick
 */
public record PlainReferenceAssemblyResult(
        String originalText,
        String assembledText,
        List<ReferenceAssemblyHit> hits,
        List<ReferenceAssemblyCandidate> candidates) {

    public PlainReferenceAssemblyResult {
        hits = List.copyOf(hits);
        candidates = List.copyOf(candidates);
    }

    public boolean changed() {
        return !hits.isEmpty();
    }

    /**
     * Single-source decoration: splice hit spans into the original text in
     * offset order. Used by the assembler on first pass and by the revert
     * path, so the two can never drift apart (R40).
     */
    public static String decorate(String originalText, List<ReferenceAssemblyHit> hits) {
        if (originalText == null || hits.isEmpty()) {
            return originalText;
        }
        List<ReferenceAssemblyHit> ordered = new ArrayList<>(hits);
        ordered.sort(Comparator.comparingInt(ReferenceAssemblyHit::start));
        StringBuilder out = new StringBuilder(originalText.length());
        int cursor = 0;
        for (ReferenceAssemblyHit hit : ordered) {
            out.append(originalText, cursor, hit.start());
            out.append(hit.canonical());
            cursor = hit.end();
        }
        out.append(originalText, cursor, originalText.length());
        return out.toString();
    }

    /**
     * Rebuild the text with ONE auto-assembled hit revoked (false-hit undo).
     * Deterministic by construction: re-applies every remaining hit on the
     * original text, so reverting the same id twice yields the same result
     * and reverts of different hits are order-independent.
     */
    public String textAfterReverting(String hitId) {
        boolean known = hits.stream().anyMatch(h -> h.id().equals(hitId));
        if (!known) {
            throw new IllegalArgumentException(
                    "reference assembly has no hit with id: " + hitId);
        }
        return decorate(originalText, hits.stream().filter(h -> !h.id().equals(hitId)).toList());
    }
}
