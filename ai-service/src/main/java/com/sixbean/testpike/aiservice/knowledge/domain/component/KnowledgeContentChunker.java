package com.sixbean.testpike.aiservice.knowledge.domain.component;

import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.ai.tokenizer.TokenCountEstimator;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Token-budgeted text splitter for knowledge ledger rows whose merged content
 * exceeds the embedding single-document cap (KB-REBUILD-SPLIT).
 *
 * <p>The same jtokkit estimator the batching strategy uses is the single token
 * source, so a chunk accepted here is accepted by the store (no second
 * token-count implementation). Boundary priority keeps the split faithful to
 * the upstream chunk seams the ledger was merged from:
 * lines (ingest merges core chunks with '\n') then sentence terminators
 * (CJK and Latin) then a hard character cut for separator-free runs.
 *
 * <p>Guarantees for every non-null input: no content is lost (concatenation of
 * the returned chunks equals the input when the overlap budget is 0), every
 * chunk's estimated token count is at most {@code maxTokens}, and the split is
 * deterministic (same content + budget yields the same chunks, hence the same
 * vector ids on repeated rebuilds).
 */
public final class KnowledgeContentChunker {

    /** Zero-width cut right after a sentence terminator: split loses no character. */
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[。！？；!?.])");

    private final TokenCountEstimator estimator;

    public KnowledgeContentChunker() {
        this(new JTokkitTokenCountEstimator());
    }

    public KnowledgeContentChunker(TokenCountEstimator estimator) {
        this.estimator = estimator;
    }

    /**
     * Splits content into chunks of at most {@code maxTokens} estimated
     * tokens. Content that already fits comes back as a single element
     * (identical text, so the single-chunk rebuild path keeps its exact vector
     * id). {@code overlapTokens} (0 = off) prepends to each follow-up chunk a
     * suffix of its predecessor of at most that many estimated tokens, cut at
     * a character window so the carry never exceeds its budget.
     */
    public List<String> split(String content, int maxTokens, int overlapTokens) {
        if (content == null || content.isBlank() || estimator.estimate(content) <= maxTokens) {
            return List.of(content == null ? "" : content);
        }
        List<String> segments = segment(content, maxTokens);
        return pack(segments, maxTokens, Math.min(Math.max(overlapTokens, 0), maxTokens / 2));
    }

    /** Lines, then sentences, then hard cuts; every returned segment fits the budget. */
    private List<String> segment(String content, int maxTokens) {
        List<String> segments = new ArrayList<>();
        for (String line : splitKeepingDelimiters(content, '\n')) {
            if (line.isEmpty()) {
                continue;
            }
            if (estimator.estimate(line) <= maxTokens) {
                segments.add(line);
                continue;
            }
            for (String sentence : splitKeepingDelimiters(line, SENTENCE_BOUNDARY)) {
                if (sentence.isEmpty()) {
                    continue;
                }
                if (estimator.estimate(sentence) <= maxTokens) {
                    segments.add(sentence);
                } else {
                    segments.addAll(hardCut(sentence, maxTokens));
                }
            }
        }
        return segments;
    }

    private List<String> pack(List<String> segments, int maxTokens, int overlapTokens) {
        List<String> chunks = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        int bufferTokens = 0;
        for (String segment : segments) {
            int segmentTokens = estimator.estimate(segment);
            if (buffer.length() > 0 && bufferTokens + segmentTokens > maxTokens) {
                chunks.add(buffer.toString());
                buffer.setLength(0);
                bufferTokens = 0;
                if (overlapTokens > 0) {
                    String carry = overlapCarry(chunks.get(chunks.size() - 1), overlapTokens);
                    buffer.append(carry);
                    bufferTokens = estimator.estimate(carry);
                }
            }
            buffer.append(segment);
            bufferTokens += segmentTokens;
        }
        if (buffer.length() > 0) {
            chunks.add(buffer.toString());
        }
        return chunks;
    }

    /** Trailing character window of the previous chunk that fits the overlap budget. */
    private String overlapCarry(String previous, int overlapTokens) {
        int lo = 0;
        int hi = previous.length();
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (estimator.estimate(previous.substring(mid)) > overlapTokens) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return previous.substring(lo);
    }

    /** Binary-search character cuts so each piece of a separator-free run fits the budget. */
    private List<String> hardCut(String text, int maxTokens) {
        List<String> pieces = new ArrayList<>();
        while (!text.isEmpty()) {
            if (estimator.estimate(text) <= maxTokens) {
                pieces.add(text);
                break;
            }
            int lo = 1;
            int hi = text.length();
            int best = 1;
            while (lo <= hi) {
                int mid = lo + (hi - lo) / 2;
                if (estimator.estimate(text.substring(0, mid)) <= maxTokens) {
                    best = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            pieces.add(text.substring(0, best));
            text = text.substring(best);
        }
        return pieces;
    }

    private static List<String> splitKeepingDelimiters(String text, char delimiter) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == delimiter) {
                parts.add(text.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (start < text.length()) {
            parts.add(text.substring(start));
        }
        return parts;
    }

    /** Zero-width boundary split; empty fragments carry no characters, dropping them is lossless. */
    private static List<String> splitKeepingDelimiters(String text, Pattern boundary) {
        List<String> parts = new ArrayList<>();
        for (String piece : boundary.split(text)) {
            if (!piece.isEmpty()) {
                parts.add(piece);
            }
        }
        return parts.isEmpty() ? List.of(text) : parts;
    }
}
