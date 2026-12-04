package com.sixbean.testpike.core.requirement.domain.component;

import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Locates the block of a target document that holds the same original text a
 * requirement was adopted from. The anchor stores a verbatim excerpt plus the
 * chunk ids that existed at adoption time; once the document is re-uploaded or
 * re-parse produces new rows, those ids point at nothing and the excerpt is the
 * only surviving evidence. The three locators run in order and the first hit
 * wins:
 * <ol>
 *   <li>verbatim containment: a chunk whose text contains the excerpt (a long
 *       leading fragment is accepted too, because stored excerpts are sometimes
 *       trimmed with an ellipsis);</li>
 *   <li>chapter and sequence proximity: the first chunk of the same chapter
 *       when the chapter is still present and the excerpt is empty or too short
 *       to compare;</li>
 *   <li>literal overlap: character-bigram overlap between the excerpt and each
 *       chunk against the hot-updatable threshold.</li>
 * </ol>
 * One locator implementation lives here; call sites never re-implement matching.
 */
@Component
public class RequirementAnchorRelocator {

    /** Hot-updatable overlap threshold used by the third locator. */
    public static final String KEY_SIMILARITY_THRESHOLD = "ai.requirement.reanchor-similarity-threshold";
    public static final String STRATEGY_EVIDENCE = "evidence-contained";
    public static final String STRATEGY_CHAPTER = "chapter-sequence";
    public static final String STRATEGY_SIMILARITY = "similarity";

    private static final double DEFAULT_THRESHOLD = 0.6;
    private static final double MIN_THRESHOLD = 0.3;
    private static final double MAX_THRESHOLD = 0.95;
    private static final int MIN_PREFIX_CHARS = 12;
    private static final int PREFIX_WINDOW = 64;

    /** One chunk row of the target document (content is the raw block text). */
    public record ChunkRow(long id, long documentId, int seq, String chapter, String content) {
    }

    /** Locator hit: which chunk matched, through which strategy, with what score. */
    public record Match(long chunkId, long documentId, String strategy, double score, int seq) {
    }

    private final SystemConfigReader configReader;

    public RequirementAnchorRelocator(SystemConfigReader configReader) {
        this.configReader = configReader;
    }

    /**
     * Returns the best chunk for the stored excerpt, or null when the pool holds
     * nothing that meets the locators' bar. The returned match always belongs to
     * the pool the caller loaded, so no second document check is needed.
     */
    public Match locate(String evidence, String chapterHint, List<ChunkRow> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return null;
        }
        String wanted = normalize(evidence);
        if (!wanted.isEmpty()) {
            for (ChunkRow chunk : chunks) {
                if (normalize(chunk.content()).contains(wanted)) {
                    return new Match(chunk.id(), chunk.documentId(), STRATEGY_EVIDENCE, 1.0, chunk.seq());
                }
            }
            if (wanted.length() >= MIN_PREFIX_CHARS) {
                for (int window : new int[]{PREFIX_WINDOW, 48, 32, 24, MIN_PREFIX_CHARS}) {
                    if (wanted.length() < window) {
                        continue;
                    }
                    String head = trimTrailingMarks(wanted.substring(0, window));
                    if (head.length() < MIN_PREFIX_CHARS) {
                        continue;
                    }
                    for (ChunkRow chunk : chunks) {
                        if (normalize(chunk.content()).contains(head)) {
                            return new Match(chunk.id(), chunk.documentId(), STRATEGY_EVIDENCE, 0.9, chunk.seq());
                        }
                    }
                }
            }
        }
        String chapter = chapterHint == null ? "" : chapterHint.trim();
        if (!chapter.isEmpty()) {
            Match best = null;
            double bestScore = -1;
            for (ChunkRow chunk : chunks) {
                if (chunk.chapter() == null || !chapter.equals(chunk.chapter().trim())) {
                    continue;
                }
                double score = wanted.isEmpty() ? 1.0 : similarity(wanted, normalize(chunk.content()));
                if (best == null || score > bestScore
                        || (score == bestScore && chunk.seq() < best.seq())) {
                    best = new Match(chunk.id(), chunk.documentId(), STRATEGY_CHAPTER, score, chunk.seq());
                    bestScore = score;
                }
            }
            if (best != null && (wanted.isEmpty() || bestScore >= threshold())) {
                return best;
            }
        }
        if (wanted.isEmpty()) {
            return null;
        }
        double threshold = threshold();
        Match best = null;
        double bestScore = 0;
        for (ChunkRow chunk : chunks) {
            double score = similarity(wanted, normalize(chunk.content()));
            if (score >= threshold && (best == null || score > bestScore
                    || (score == bestScore && chunk.seq() < best.seq()))) {
                best = new Match(chunk.id(), chunk.documentId(), STRATEGY_SIMILARITY, score, chunk.seq());
                bestScore = score;
            }
        }
        return best;
    }

    /** Effective threshold: missing, unparsable or out-of-range values fall back
     *  to the factory default so a dirty row can never switch matching off. */
    public double threshold() {
        String raw = configReader.getString(KEY_SIMILARITY_THRESHOLD, null);
        if (raw == null) {
            return DEFAULT_THRESHOLD;
        }
        try {
            double parsed = Double.parseDouble(raw);
            return parsed >= MIN_THRESHOLD && parsed <= MAX_THRESHOLD ? parsed : DEFAULT_THRESHOLD;
        } catch (NumberFormatException e) {
            return DEFAULT_THRESHOLD;
        }
    }

    /** Whitespace and case are formatting, not content: both sides lose them
     *  before any comparison so a re-parse cannot break a verbatim match. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch)) {
                continue;
            }
            out.append(Character.toLowerCase(ch));
        }
        return out.toString();
    }

    /** Stored excerpts are often trimmed with a trailing ellipsis (the extraction
     *  prompt truncates long blocks); the marker is not part of the document text,
     *  so prefix candidates lose their trailing punctuation before comparison. */
    static String trimTrailingMarks(String text) {
        int end = text.length();
        while (end > 0 && "…。．.,，;；:：、".indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return text.substring(0, end);
    }

    /** Character-bigram Jaccard overlap: works for prose without word
     *  segmentation, which Chinese blocks do not have. */
    static double similarity(String left, String right) {
        Set<String> a = bigrams(left);
        Set<String> b = bigrams(right);
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        int shared = 0;
        for (String token : a) {
            if (b.contains(token)) {
                shared++;
            }
        }
        int union = a.size() + b.size() - shared;
        return union == 0 ? 0 : (double) shared / union;
    }

    private static Set<String> bigrams(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null) {
            return tokens;
        }
        String lowered = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i + 1 < lowered.length(); i++) {
            tokens.add(lowered.substring(i, i + 2));
        }
        if (lowered.length() == 1) {
            tokens.add(lowered);
        }
        return tokens;
    }
}
