package com.sixbean.testpike.common.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Single source for the "closest existing keys" hint appended to missing-key
 * rejections on the server side, mirroring executor/driver/ref_suggest.py so
 * both layers phrase one judgement the same way (shared grammar rule R40).
 *
 * <p>Ranking: plain Levenshtein distance ascending, ties broken
 * lexicographically; the identical name is never suggested. The candidate cap
 * is a hot configuration key (ref.suggest.max-candidates, shipped default 3,
 * hard ceiling 50); an absent or out-of-range value falls back to the default,
 * and 0 disables candidates while keeping the entry-path sentence — exactly
 * the executor carrier semantics.
 *
 * <p>User-visible wording lives in the bundled locale resource
 * (/locale/missing_key_candidates.json), never in code (language rule R79).
 * The executor golden file on the test classpath pins byte equality; if one
 * side drifts the equivalence test turns red.
 */
public final class MissingKeyCandidates {

    /** Hot key naming the candidate cap; the dispatch carrier mirrors it. */
    public static final String CONFIG_KEY_LIMIT = "ref.suggest.max-candidates";
    public static final int DEFAULT_LIMIT = 3;
    public static final int MAX_LIMIT_CEILING = 50;

    private static final String RESOURCE = "/locale/missing_key_candidates.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static volatile JsonNode text;

    private MissingKeyCandidates() {
    }

    /** Two-row dynamic programming Levenshtein distance (case sensitive). */
    public static int distance(String a, String b) {
        String left = a == null ? "" : a;
        String right = b == null ? "" : b;
        if (left.equals(right)) {
            return 0;
        }
        if (left.isEmpty() || right.isEmpty()) {
            return Math.max(left.length(), right.length());
        }
        int[] prev = new int[right.length() + 1];
        int[] curr = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev;
            prev = curr;
            curr = swap;
        }
        return prev[right.length()];
    }

    /** Existing key names nearest to the missing one, cap enforced. */
    public static List<String> rank(String missingKey, Collection<?> existingKeys, int limit) {
        if (limit <= 0 || missingKey == null || missingKey.isEmpty()) {
            return List.of();
        }
        Set<String> names = new TreeSet<>();
        for (Object key : existingKeys) {
            String name = String.valueOf(key);
            if (!name.equals(missingKey)) {
                names.add(name);
            }
        }
        return names.stream()
                .sorted(Comparator.comparingInt((String n) -> distance(missingKey, n)))
                .limit(limit)
                .collect(Collectors.toList());
    }

    /** Carrier/config parse mirroring the executor options: invalid falls to default. */
    public static int resolveLimit(String raw) {
        if (raw != null && !raw.isBlank()) {
            try {
                int value = Integer.parseInt(raw.trim());
                if (value >= 0 && value <= MAX_LIMIT_CEILING) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // fall through to the shipped default below
            }
        }
        return DEFAULT_LIMIT;
    }

    /** Request locale tag collapses to the two shipped wording tracks. */
    public static String localeFrom(String tag) {
        return tag != null && tag.toLowerCase().startsWith("en") ? "en" : "zh";
    }

    /**
     * Candidate + entry-path sentence appended to a rejection message; the
     * original rejection stays byte-identical in front of it. Returns "" when
     * the domain has no entry and nothing ranked (nothing to add).
     */
    public static String clause(String domain, List<String> missingKeys,
                                Collection<?> existingKeys, int limit, String locale) {
        String track = localeFrom(locale);
        JsonNode labels = text().path("labels").path(track);
        String joiner = text().path("joiner").path(track).asText();
        String conj = text().path("conj").path(track).asText();
        List<String> parts = new ArrayList<>();
        List<String> joinedRanked = new ArrayList<>();
        List<String> prefixed = new ArrayList<>();
        for (String missing : missingKeys == null ? List.<String>of() : missingKeys) {
            List<String> ranked = rank(missing, existingKeys, limit);
            if (!ranked.isEmpty()) {
                String body = String.join(joiner, ranked);
                joinedRanked.add(body);
                prefixed.add(missing + "->" + body);
            }
        }
        if (!joinedRanked.isEmpty()) {
            String body = joinedRanked.size() == 1
                    ? joinedRanked.get(0)
                    : String.join(conj, prefixed);
            parts.add(labels.path("candidates").asText() + labels.path("colon").asText() + body);
        }
        String path = text().path("domains").path(domain == null ? "" : domain)
                .path(track).asText("");
        if (!path.isEmpty()) {
            parts.add(labels.path("entry").asText() + labels.path("colon").asText() + path);
        }
        if (parts.isEmpty()) {
            return "";
        }
        return conj + String.join(conj, parts);
    }

    private static JsonNode text() {
        JsonNode local = text;
        if (local == null) {
            synchronized (MissingKeyCandidates.class) {
                local = text;
                if (local == null) {
                    try (InputStream in = MissingKeyCandidates.class.getResourceAsStream(RESOURCE)) {
                        if (in == null) {
                            throw new IllegalStateException(
                                    "candidate wording resource missing: " + RESOURCE);
                        }
                        local = MAPPER.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                        text = local;
                    } catch (Exception unreadable) {
                        throw new IllegalStateException(
                                "candidate wording resource unreadable: " + RESOURCE, unreadable);
                    }
                }
            }
        }
        return local;
    }
}
