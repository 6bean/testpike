package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-section quota for the prototype summary card. A whole-card tail cut
 * removed every later section without a trace; the requirement annotation
 * lines sit last and are often the only carrier of the fact, so the card is
 * cut section by section instead: each section announces its own cut, the
 * annotation section gets a wider quota, and whatever the total quota still
 * has to give up is named on the card. Pure text work, no model call, no
 * configuration read — the caller passes the three live quotas.
 */
public final class VisionSummarySectionCapper {

    /** Marker written inside a section cut by its own quota. */
    static final String SECTION_CUT_TEMPLATE = "【本节超长已截断；保留前 %d 字】";

    /** Note naming the trailing sections the total quota removed. */
    static final String DROP_NOTE_TEMPLATE = "…（超出总量上限 %d 字符，后段小节已略去：%s）";

    /** Last-resort visible cut when even the kept sections exceed the total. */
    static final String TOTAL_CUT_TEMPLATE = "…（超出上限 %d 字符已截断）";

    /** Label used when a card carries no heading at all. */
    static final String WHOLE_CARD_LABEL = "全文";

    private static final Pattern CIRCLED_HEADING =
            Pattern.compile("^[①-⑥]\\s*([^：:]*)");

    private VisionSummarySectionCapper() {
    }

    /**
     * Apply the three quotas to one card: per-section cut (annotation sections
     * use their own wider quota), then the total quota which may drop trailing
     * non-annotation sections but never the annotation text.
     */
    public static VisionSummaryCapResult cap(String content, int totalMax, int sectionMax,
                                             int annotationMax) {
        if (content == null || content.isEmpty()) {
            return VisionSummaryCapResult.untouched("");
        }
        int totalQuota = Math.max(1, totalMax);
        int sectionQuota = Math.max(1, sectionMax);
        int annotationQuota = Math.max(1, annotationMax);

        List<Span> spans = split(content);
        List<String> cutSections = new ArrayList<>();
        for (Span span : spans) {
            String body = content.substring(span.bodyStart, span.end);
            int quota = span.annotation ? annotationQuota : sectionQuota;
            if (body.length() > quota) {
                span.keptBody = body.substring(0, quota)
                        + String.format(SECTION_CUT_TEMPLATE, quota);
                cutSections.add(span.title);
            } else {
                span.keptBody = body;
            }
        }

        List<String> dropped = new ArrayList<>();
        String text = join(content, spans, dropped, totalQuota);
        while (text.length() > totalQuota) {
            Span victim = lastDroppable(spans);
            if (victim == null) {
                break;
            }
            victim.dropped = true;
            cutSections.remove(victim.title);
            dropped.add(0, victim.title);
            text = join(content, spans, dropped, totalQuota);
        }
        if (text.length() > totalQuota) {
            String note = String.format(TOTAL_CUT_TEMPLATE, totalQuota);
            int keep = Math.max(0, totalQuota - note.length());
            text = text.substring(0, Math.min(keep, text.length()))
                    + note;
            if (cutSections.isEmpty() && dropped.isEmpty()) {
                cutSections.add(spans.get(0).title);
            }
        }
        return new VisionSummaryCapResult(text, cutSections, dropped);
    }

    private static String join(String content, List<Span> spans, List<String> dropped,
                               int totalQuota) {
        StringBuilder text = new StringBuilder(content.length());
        for (Span span : spans) {
            if (span.dropped) {
                continue;
            }
            text.append(content, span.headingStart, span.bodyStart).append(span.keptBody);
        }
        if (!dropped.isEmpty()) {
            text.append(String.format(DROP_NOTE_TEMPLATE, totalQuota, String.join("、", dropped)));
        }
        return text.toString();
    }

    /** Last section that may still be dropped: never an annotation carrier, never the only section left. */
    private static Span lastDroppable(List<Span> spans) {
        long remaining = spans.stream().filter(span -> !span.dropped).count();
        if (remaining <= 1) {
            return null;
        }
        for (int i = spans.size() - 1; i >= 0; i--) {
            if (!spans.get(i).dropped && !spans.get(i).annotation) {
                return spans.get(i);
            }
        }
        return null;
    }

    /**
     * Split the card into heading-anchored spans. A heading line starts with
     * {@code #} or a circled number, the two shapes the summary contract can
     * produce; a card without any heading is one span labelled
     * {@link #WHOLE_CARD_LABEL}.
     */
    private static List<Span> split(String content) {
        List<Span> spans = new ArrayList<>();
        int offset = 0;
        while (offset < content.length()) {
            int lineEnd = content.indexOf('\n', offset);
            int end = lineEnd < 0 ? content.length() : lineEnd;
            String title = headingTitle(content.substring(offset, end));
            if (title != null) {
                int bodyStart = bodyStartOffset(content, offset, end);
                spans.add(new Span(offset, bodyStart, title, isAnnotationSection(title)));
            }
            offset = end + 1;
        }
        if (spans.isEmpty()) {
            return List.of(new Span(0, 0, WHOLE_CARD_LABEL, false, content.length()));
        }
        for (int i = 0; i < spans.size(); i++) {
            spans.get(i).end = i + 1 < spans.size() ? spans.get(i + 1).headingStart : content.length();
        }
        return spans;
    }

    /**
     * Body start of a heading line: for {@code #} headings the body begins on
     * the next line, for circled-number headings the text after the colon on
     * the same line is body (that is where the model puts the answer).
     */
    private static int bodyStartOffset(String content, int lineStart, int lineEnd) {
        String line = content.substring(lineStart, lineEnd);
        if (!line.trim().startsWith("#")) {
            int colon = line.indexOf('：');
            if (colon < 0) {
                colon = line.indexOf(':');
            }
            if (colon >= 0) {
                return Math.min(lineStart + colon + 1, lineEnd);
            }
        }
        return lineEnd < content.length() ? lineEnd + 1 : lineEnd;
    }

    /** Section title carried by a heading line, or null when the line is body text. */
    private static String headingTitle(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("#")) {
            String bare = trimmed.replaceFirst("^#+", "").trim();
            while (bare.endsWith("#")) {
                bare = bare.substring(0, bare.length() - 1).trim();
            }
            return bare;
        }
        Matcher circled = CIRCLED_HEADING.matcher(trimmed);
        if (circled.find()) {
            String bare = circled.group(1).trim();
            return bare.isEmpty() ? null : bare;
        }
        return null;
    }

    /** Annotation sections carry the requirement lines and are protected from the total quota. */
    static boolean isAnnotationSection(String title) {
        return title.contains("需求标注") || title.contains("编号标注");
    }

    /** One heading-anchored segment of the card, with its own kept body. */
    private static final class Span {

        private final int headingStart;
        private final int bodyStart;
        private final String title;
        private final boolean annotation;
        private int end;
        private String keptBody;
        private boolean dropped;

        private Span(int headingStart, int bodyStart, String title, boolean annotation) {
            this.headingStart = headingStart;
            this.bodyStart = bodyStart;
            this.title = title;
            this.annotation = annotation;
        }

        private Span(int headingStart, int bodyStart, String title, boolean annotation, int end) {
            this(headingStart, bodyStart, title, annotation);
            this.end = end;
        }
    }
}
