package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.document.api.dto.ImageSummaryGap;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic word comparison between the archived OCR text of a picture and
 * the summary rendered for the reviewer, answering "what does the picture say
 * that the summary never wrote".
 * <p>No model call by design: a second model pass would turn OCR noise into
 * invented conclusions, and the reviewer needs reproducibile hints, not prose.
 * The rules are fixed and explainable: text is cut at every separator into
 * runs; a short CJK run is a table cell or label and counts as one word, a long
 * CJK run has no separator left so it is expanded into character windows of the
 * configured minimum length; latin words are lowercased. A word is "written"
 * when the normalized summary contains it. Common function words are dropped so
 * the list stays actionable.
 */
public final class ImageSummaryGapKeywords {

    /** The picture has no archived OCR text, so nothing can be compared. */
    public static final String REASON_NO_OCR_TEXT = "no-ocr-text";
    /** The summary is still blank; every picture word counts as missing. */
    public static final String REASON_NO_SUMMARY = "no-summary";

    /** Runs of CJK characters or latin/digit words; everything else is a separator. */
    private static final Pattern RUNS =
            Pattern.compile("[\\u4e00-\\u9fff]+|[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final Pattern CJK_ONLY = Pattern.compile("[\\u4e00-\\u9fff]+");

    /**
     * A CJK run up to this length is a cell or label read off the picture and is
     * kept whole; anything longer is a sentence without separators and is
     * expanded into windows.
     */
    private static final int WHOLE_CELL_MAX_CHARS = 6;

    /** Function words carry no review value; dropping them keeps the list readable. */
    private static final Set<String> STOP_WORDS = Set.of(
            "这个", "那个", "我们", "你们", "他们", "可以", "就是", "还是", "因为", "所以",
            "如果", "然后", "已经", "没有", "以及", "并且", "或者", "但是", "的的");

    private ImageSummaryGapKeywords() {
    }

    /**
     * @param summary rendered summary text (model card plus human supplement)
     * @param ocrText archived OCR text of the picture
     * @param minLen  shortest character run counted as a word (>= 1)
     * @param max     upper bound of the returned list (>= 1)
     */
    public static ImageSummaryGap compute(String summary, String ocrText, int minLen, int max) {
        int floor = Math.max(1, minLen);
        int cap = Math.max(1, max);
        if (ocrText == null || ocrText.isBlank()) {
            return new ImageSummaryGap(List.of(), REASON_NO_OCR_TEXT);
        }
        String normalizedSummary = normalize(summary);
        LinkedHashSet<String> missing = new LinkedHashSet<>();
        for (String word : words(ocrText, floor)) {
            if (STOP_WORDS.contains(word)) {
                continue;
            }
            if (covered(normalizedSummary, word)) {
                continue;
            }
            missing.add(word);
            if (missing.size() >= cap) {
                break;
            }
        }
        return new ImageSummaryGap(List.copyOf(missing),
                normalizedSummary.isEmpty() ? REASON_NO_SUMMARY : null);
    }

    private static List<String> words(String text, int floor) {
        List<String> words = new ArrayList<>();
        Matcher runs = RUNS.matcher(text);
        while (runs.find()) {
            String run = runs.group();
            if (CJK_ONLY.matcher(run).matches()) {
                if (run.length() < floor) {
                    continue;
                }
                if (run.length() <= WHOLE_CELL_MAX_CHARS) {
                    words.add(run);
                } else {
                    for (int i = 0; i + floor <= run.length(); i++) {
                        words.add(run.substring(i, i + floor));
                    }
                }
            } else {
                String word = run.toLowerCase(Locale.ROOT);
                if (word.length() >= floor) {
                    words.add(word);
                }
            }
        }
        return words;
    }

    private static boolean covered(String normalizedSummary, String word) {
        if (normalizedSummary.isEmpty()) {
            return false;
        }
        if (CJK_ONLY.matcher(word).matches()) {
            return normalizedSummary.contains(word);
        }
        return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(word) + "(?![a-z0-9])")
                .matcher(normalizedSummary).find();
    }

    /** Lowercase latin, drop separators; CJK characters stay as they are. */
    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        Matcher runs = RUNS.matcher(text.toLowerCase(Locale.ROOT));
        while (runs.find()) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(runs.group());
        }
        return out.toString();
    }
}
