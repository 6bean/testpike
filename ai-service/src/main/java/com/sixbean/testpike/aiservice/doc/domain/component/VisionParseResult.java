package com.sixbean.testpike.aiservice.doc.domain.component;

import com.sixbean.testpike.common.util.JsonOutputExtractor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Verdict of one parsed vision answer: either a validated structure or the
 * verbatim text kept as a fallback. A fallback never carries a structure,
 * so a caller cannot mistake a degraded answer for a structured one.
 *
 * @param format  {@link #FORMAT_JSON} or {@link #FORMAT_TEXT_FALLBACK}
 * @param json    validated structure (null on the fallback path)
 * @param text    verbatim answer text (the original answer on the fallback path)
 * @param defects named reasons why the answer needed a repair or a fallback;
 *                empty only when the answer arrived clean
 */
public record VisionParseResult(String format, JsonNode json, String text, List<String> defects) {

    public static final String FORMAT_JSON = "json";
    public static final String FORMAT_TEXT_FALLBACK = "text-fallback";

    public boolean structured() {
        return FORMAT_JSON.equals(format);
    }
}
