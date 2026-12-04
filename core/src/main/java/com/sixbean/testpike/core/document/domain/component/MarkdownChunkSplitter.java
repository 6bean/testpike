package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


@Component
public class MarkdownChunkSplitter {

 
    static final int CHUNK_CHAR_BUDGET = 480;
    static final String TABLE_ATOMIC_ENABLED_KEY = "ai.doc.table-atomic.enabled";

    private static final Logger log = LoggerFactory.getLogger(MarkdownChunkSplitter.class);
    /** Width reserved for the continuation marker line when packing one table shard. */
    private static final int CONTINUATION_MARKER_RESERVE = 12;

    private final SystemConfigReader systemConfigReader;

    public MarkdownChunkSplitter(SystemConfigReader systemConfigReader) {
        this.systemConfigReader = systemConfigReader;
    }

    
    private static final int CHAPTER_MAX_LEN = 200;

    
    /**
     * Dispatch: table-atomic on (factory default) groups pipe tables and fenced
     * blocks into indivisible units; off keeps the legacy character-level split
     * byte for byte as the rollback channel.
     */
    public List<ChunkPiece> split(String text) {
        if (!systemConfigReader.getBoolean(TABLE_ATOMIC_ENABLED_KEY, true)) {
            return splitLegacy(text);
        }
        return splitAtomic(text);
    }

    private List<ChunkPiece> splitLegacy(String text) {
        List<ChunkPiece> pieces = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return pieces;
        }
        String[] headings = new String[7];
        StringBuilder pending = new StringBuilder();
        String pendingChapter = null;
        int currentLevel = 0;

        for (String block : text.replace("\r\n", "\n").replace('\r', '\n')
                .split("\n{2,}|(?<!\n)\n(?!\n)")) {
            String trimmed = block.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            int level = headingLevel(trimmed);
            if (level > 0) {
                pendingChapter = flush(pieces, pendingChapter, pending);
                String title = trimmed.substring(level).strip();
                headings[level] = title;
                for (int deeper = level + 1; deeper <= 6; deeper++) {
                    headings[deeper] = null;
                }
                currentLevel = level;
                continue;
            }
            String chapter = chapterOf(headings);
            if (pending.length() > 0 && (!Objects.equals(chapter, pendingChapter)
                    || pending.length() + trimmed.length() > CHUNK_CHAR_BUDGET)) {
                pendingChapter = flush(pieces, pendingChapter, pending);
            }
            if (pendingChapter == null) {
                pendingChapter = chapter;
            }
            if (trimmed.length() > CHUNK_CHAR_BUDGET) {
                pendingChapter = flush(pieces, pendingChapter, pending);
                pendingChapter = chapter;
                appendResplit(pieces, chapter, trimmed);
                continue;
            }
            if (pending.length() > 0) {
                pending.append("\n");
            }
            pending.append(trimmed);
        }
        flush(pieces, pendingChapter, pending);
        return pieces;
    }

    
    private static int headingLevel(String block) {
        if (block.startsWith("```")) {
            return -1;
        }
        for (int level = 1; level <= 6; level++) {
            String prefix = "#".repeat(level);
            if (block.startsWith(prefix) && block.length() > level
                    && block.charAt(level) == ' ') {
                if (level == 6 && block.length() > 7 && block.charAt(7) == '#') {
                    return -1;
                }
                return level;
            }
        }
        return -1;
    }

    private static String chapterOf(String[] headings) {
        StringBuilder sb = new StringBuilder();
        for (int level = 1; level <= 6; level++) {
            if (headings[level] == null) {
                break;
            }
            if (sb.length() > 0) {
                sb.append(" > ");
            }
            sb.append(headings[level]);
        }
        String chapter = sb.toString();
        if (chapter.length() > CHAPTER_MAX_LEN) {
            chapter = chapter.substring(0, CHAPTER_MAX_LEN);
        }
        return chapter.isEmpty() ? null : chapter;
    }

    
    private static void appendResplit(List<ChunkPiece> pieces, String chapter, String paragraph) {
        for (int from = 0; from < paragraph.length(); from += CHUNK_CHAR_BUDGET) {
            String slice = paragraph.substring(from,
                    Math.min(paragraph.length(), from + CHUNK_CHAR_BUDGET));
            if (!slice.isBlank()) {
                pieces.add(new ChunkPiece(chapter, slice));
            }
        }
    }

    
    private static String flush(List<ChunkPiece> pieces, String chapter, StringBuilder pending) {
        if (pending.length() > 0) {
            String content = pending.toString().strip();
            if (!content.isEmpty()) {
                pieces.add(new ChunkPiece(chapter, content));
            }
            pending.setLength(0);
        }
        return null;
    }

    /**
     * Atomic path: consecutive pipe rows that open with a header + separator pair
     * form one table unit; ``` fences form one code unit. Units within budget join
     * the pending accumulation exactly like plain blocks; an over-budget table
     * shards by whole data rows (header copy in front, continuation marker at the
     * tail), an over-budget fence stays one piece and is only counted with a WARN.
     */
    private List<ChunkPiece> splitAtomic(String text) {
        List<ChunkPiece> pieces = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return pieces;
        }
        String[] headings = new String[7];
        StringBuilder pending = new StringBuilder();
        String pendingChapter = null;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String trimmed = lines[i].strip();
            if (trimmed.isEmpty()) {
                i++;
                continue;
            }
            if (trimmed.startsWith("```")) {
                int start = i++;
                while (i < lines.length && !lines[i].strip().startsWith("```")) {
                    i++;
                }
                if (i < lines.length) {
                    i++;
                }
                String unit = joinStripped(lines, start, i);
                if (unit.length() > CHUNK_CHAR_BUDGET) {
                    pendingChapter = flush(pieces, pendingChapter, pending);
                    log.warn("Fenced block of {} chars exceeds the chunk budget {} and is kept whole",
                            unit.length(), CHUNK_CHAR_BUDGET);
                    pieces.add(new ChunkPiece(chapterOf(headings), unit));
                } else {
                    pendingChapter = contribute(pieces, headings, pending, pendingChapter, unit);
                }
                continue;
            }
            int level = headingLevel(trimmed);
            if (level > 0) {
                pendingChapter = flush(pieces, pendingChapter, pending);
                String title = trimmed.substring(level).strip();
                headings[level] = title;
                for (int deeper = level + 1; deeper <= 6; deeper++) {
                    headings[deeper] = null;
                }
                i++;
                continue;
            }
            if (trimmed.startsWith("|")) {
                int start = i++;
                while (i < lines.length && !lines[i].strip().isEmpty()
                        && lines[i].strip().startsWith("|")) {
                    i++;
                }
                List<String> rows = new ArrayList<>();
                for (int k = start; k < i; k++) {
                    String row = lines[k].strip();
                    if (!row.isEmpty()) {
                        rows.add(row);
                    }
                }
                if (rows.size() >= 2 && isTableSeparator(rows.get(1))) {
                    String unit = String.join("\n", rows);
                    if (unit.length() > CHUNK_CHAR_BUDGET) {
                        pendingChapter = flush(pieces, pendingChapter, pending);
                        emitTableShards(pieces, chapterOf(headings), rows);
                    } else {
                        pendingChapter = contribute(pieces, headings, pending, pendingChapter, unit);
                    }
                } else {
                    for (String row : rows) {
                        pendingChapter = contribute(pieces, headings, pending, pendingChapter, row);
                    }
                }
                continue;
            }
            pendingChapter = contribute(pieces, headings, pending, pendingChapter, trimmed);
            i++;
        }
        flush(pieces, pendingChapter, pending);
        return pieces;
    }

    /** Accumulation semantics shared with the legacy path (same flush and resplit order). */
    private static String contribute(List<ChunkPiece> pieces, String[] headings,
            StringBuilder pending, String pendingChapter, String block) {
        String chapter = chapterOf(headings);
        if (pending.length() > 0 && (!Objects.equals(chapter, pendingChapter)
                || pending.length() + block.length() > CHUNK_CHAR_BUDGET)) {
            pendingChapter = flush(pieces, pendingChapter, pending);
        }
        if (pendingChapter == null) {
            pendingChapter = chapter;
        }
        if (block.length() > CHUNK_CHAR_BUDGET) {
            pendingChapter = flush(pieces, pendingChapter, pending);
            pendingChapter = chapter;
            appendResplit(pieces, chapter, block);
            return pendingChapter;
        }
        if (pending.length() > 0) {
            pending.append("\n");
        }
        pending.append(block);
        return pendingChapter;
    }

    /** Shard one over-budget table by whole data rows, header copy on every shard. */
    private static void emitTableShards(List<ChunkPiece> pieces, String chapter, List<String> rows) {
        String head = rows.get(0) + "\n" + rows.get(1);
        List<List<String>> shards = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int currentLen = head.length();
        for (int k = 2; k < rows.size(); k++) {
            String row = rows.get(k);
            if (!current.isEmpty()
                    && currentLen + row.length() + 1 + CONTINUATION_MARKER_RESERVE > CHUNK_CHAR_BUDGET) {
                shards.add(current);
                current = new ArrayList<>();
                currentLen = head.length();
            }
            current.add(row);
            currentLen += row.length() + 1;
        }
        if (!current.isEmpty()) {
            shards.add(current);
        }
        if (shards.isEmpty()) {
            shards.add(new ArrayList<>());
        }
        int total = shards.size();
        for (int s = 0; s < total; s++) {
            StringBuilder shard = new StringBuilder(head);
            for (String row : shards.get(s)) {
                shard.append('\n').append(row);
            }
            if (s < total - 1) {
                shard.append("\n（表格续 ").append(s + 1).append('/').append(total).append('）');
            }
            if (shard.length() > CHUNK_CHAR_BUDGET) {
                log.warn("Table shard {}/{} keeps an oversized row of {} chars whole",
                        s + 1, total, shard.length());
            }
            pieces.add(new ChunkPiece(chapter, shard.toString()));
        }
    }

    private static String joinStripped(String[] lines, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int k = from; k < to; k++) {
            String line = lines[k].strip();
            if (line.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    /** Shape-only test (pipes, dashes, colons, spaces) — no semantic guessing. */
    private static boolean isTableSeparator(String row) {
        return row.matches("[|\\s:-]+") && row.contains("-") && row.contains("|");
    }
}
