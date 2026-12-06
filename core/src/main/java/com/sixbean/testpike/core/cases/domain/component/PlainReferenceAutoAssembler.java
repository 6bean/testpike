package com.sixbean.testpike.core.cases.domain.component;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain-language auto-assembly over the three project data families
 * (environment parameters / test data pool / credentials).
 *
 * <p>Why this exists: reference dialects used to be hand-typed in step
 * descriptions and generated artifacts, while the project catalog already
 * knows every legal key. When a plain token names exactly one catalog key
 * the canonical {@code {{NS:key}}} form is added automatically; when the
 * token is ambiguous the caller receives a draft candidate for the
 * one-click confirm door instead.
 *
 * <p>Shape follows the anchor-derivation precedent
 * ({@link CaseStepAnchorNormalizer}): the component reads, it never
 * invents. Hard boundaries (fail-closed, same red line as the resolver):
 * <ul>
 *   <li>no reference is fabricated for a key absent from the catalog and
 *       nothing is silently emptied or backfilled;</li>
 *   <li>already-canonical {@code {{...}}} spans, dotted identifier paths
 *       and bare {@code ns:key} / {@code key:} fragments are author
 *       partial forms and are never re-cut;</li>
 *   <li>tokens shorter than the caller floor are ignored (noise guard;
 *       the floor value arrives from the hot-updatable sys config once
 *       the consumer wiring lands, the constant here is only the fallback);</li>
 *   <li>every applied hit is individually revocable through
 *       {@link PlainReferenceAssemblyResult#textAfterReverting(String)}.</li>
 * </ul>
 */
@Component
public class PlainReferenceAutoAssembler {

    /** Families eligible for auto-decoration; heads match the reference-namespace ledger. */
    private static final Set<String> SUPPORTED_FAMILIES = Set.of("ENV", "DATA", "CRED");

    /** Identifier shape accepted by the ledger key grammar for these heads. */
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** Whole canonical dialect spans; tokens inside are never re-decorated. */
    private static final Pattern CANONICAL_SPAN = Pattern.compile("\\{\\{[^{}]*}}");

    /** Fallback noise floor when the caller does not pass a configured value. */
    static final int DEFAULT_MIN_TOKEN_LENGTH = 3;

    /**
     * Assemble with the fallback floor.
     *
     * @param text         step description or generated-artifact string field
     * @param keysByFamily project catalog: family (ENV/DATA/CRED) to key spellings
     * @return decoration outcome (hits + ambiguous candidates)
     */
    public PlainReferenceAssemblyResult assemble(String text, Map<String, List<String>> keysByFamily) {
        return assemble(text, keysByFamily, DEFAULT_MIN_TOKEN_LENGTH);
    }

    /**
     * Assemble one text against the project catalog.
     *
     * @param text          description or generated string field; null/blank passes through
     * @param keysByFamily  catalog per family; unknown/blank families are refused
     * @param minTokenLength noise floor, tokens shorter than this are ignored
     */
    public PlainReferenceAssemblyResult assemble(String text,
                                                 Map<String, List<String>> keysByFamily,
                                                 int minTokenLength) {
        Map<String, Set<ReferenceCatalogKey>> index = indexCatalog(keysByFamily);
        if (text == null || text.isEmpty()) {
            return new PlainReferenceAssemblyResult(text, text, List.of(), List.of());
        }
        List<int[]> blocked = canonicalSpans(text);
        List<ReferenceAssemblyHit> hits = new ArrayList<>();
        List<ReferenceAssemblyCandidate> candidates = new ArrayList<>();
        Matcher matcher = TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            if (overlaps(blocked, start, end) || partialAuthorForm(text, start, end)) {
                continue;
            }
            String token = matcher.group();
            if (token.length() < minTokenLength) {
                continue;
            }
            Set<ReferenceCatalogKey> matches = index.get(token.toLowerCase(Locale.ROOT));
            if (matches == null) {
                continue;
            }
            if (matches.size() == 1) {
                ReferenceCatalogKey key = matches.iterator().next();
                String canonical = "{{" + key.family() + ":" + key.spelling() + "}}";
                hits.add(new ReferenceAssemblyHit(
                        key.family() + ":" + key.spelling() + "@" + start,
                        key.family(), key.spelling(), token, start, end, canonical));
            } else {
                List<String> proposals = matches.stream()
                        .map(k -> "{{" + k.family() + ":" + k.spelling() + "}}")
                        .sorted()
                        .toList();
                candidates.add(new ReferenceAssemblyCandidate(token, start, end, proposals));
            }
        }
        String assembled = PlainReferenceAssemblyResult.decorate(text, hits);
        return new PlainReferenceAssemblyResult(text, assembled, hits, candidates);
    }

    /**
     * Lower-case lookup index of the catalog; refuses families outside the
     * three supported heads (a retired family such as PACK resurrecting
     * through a caller argument is a contract bug, not data).
     */
    private static Map<String, Set<ReferenceCatalogKey>> indexCatalog(Map<String, List<String>> keysByFamily) {
        Map<String, Set<ReferenceCatalogKey>> index = new HashMap<>();
        if (keysByFamily == null) {
            return index;
        }
        for (Map.Entry<String, List<String>> entry : keysByFamily.entrySet()) {
            String family = entry.getKey();
            if (family == null || !SUPPORTED_FAMILIES.contains(family.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException(
                        "reference auto-assembly accepts only the ENV / DATA / CRED families, got: "
                                + family + " — retired or unknown heads must not reach this door");
            }
            String head = family.toUpperCase(Locale.ROOT);
            for (String spelling : entry.getValue()) {
                if (spelling == null || spelling.isBlank()) {
                    throw new IllegalArgumentException(
                            "catalog family " + head + " carries a blank key spelling");
                }
                index.computeIfAbsent(spelling.toLowerCase(Locale.ROOT), k -> new LinkedHashSet<>())
                        .add(new ReferenceCatalogKey(head, spelling));
            }
        }
        return index;
    }

    private static List<int[]> canonicalSpans(String text) {
        List<int[]> spans = new ArrayList<>();
        Matcher span = CANONICAL_SPAN.matcher(text);
        while (span.find()) {
            spans.add(new int[]{span.start(), span.end()});
        }
        return spans;
    }

    private static boolean overlaps(List<int[]> spans, int start, int end) {
        for (int[] span : spans) {
            if (start < span[1] && end > span[0]) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the token sits inside a partial author form: a dotted
     * identifier path ({@code api.timeout}) or a bare {@code ns:key} /
     * {@code key:value} fragment. A trailing sentence period is NOT such a
     * form (English prose must stay decorated), hence the word-character
     * look-around on the far side of the separator.
     */
    private static boolean partialAuthorForm(String text, int start, int end) {
        char before = charAt(text, start - 1);
        char after = charAt(text, end);
        if (before == ':' || after == ':') {
            return true;
        }
        boolean dottedPathBefore = before == '.' && isWordChar(charAt(text, start - 2));
        boolean dottedPathAfter = after == '.' && isWordChar(charAt(text, end + 1));
        return dottedPathBefore || dottedPathAfter;
    }

    private static char charAt(String text, int i) {
        return i >= 0 && i < text.length() ? text.charAt(i) : '\0';
    }

    private static boolean isWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    /** Exposed for callers that build the catalog from three domain queries. */
    public static Map<String, List<String>> catalogOf(List<String> envKeys,
                                                      List<String> dataKeys,
                                                      List<String> credKeys) {
        Map<String, List<String>> catalog = new HashMap<>();
        catalog.put("ENV", envKeys == null ? List.of() : envKeys);
        catalog.put("DATA", dataKeys == null ? List.of() : dataKeys);
        catalog.put("CRED", credKeys == null ? List.of() : credKeys);
        return catalog;
    }

}
