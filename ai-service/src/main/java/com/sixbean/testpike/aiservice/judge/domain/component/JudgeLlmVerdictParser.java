package com.sixbean.testpike.aiservice.judge.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


@Component
public class JudgeLlmVerdictParser {

    private final ObjectMapper objectMapper;

    public JudgeLlmVerdictParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public JudgeVerdict parse(String content, List<String> dimensionNames, String evidenceText) {
        return parse(content, dimensionNames, evidenceText, false);
    }

    /**
     * Parses a judge reply. In decomposed mode every dimension must carry atomic
     * sub-questions, each with a verbatim anchor; one ungrounded sub-question voids
     * that dimension score while the evidence rows stay on the table for review.
     */
    public JudgeVerdict parse(String content, List<String> dimensionNames, String evidenceText,
                              boolean decomposed) {
        JsonNode root;
        try {
            root = objectMapper.readTree(stripFence(content));
        } catch (Exception e) {
            throw new ServiceException("裁判回包不是合法 JSON，无法判分："
                    + truncate(content));
        }
        JsonNode dims = root.path("dimensions");
        if (!dims.isArray()) {
            throw new ServiceException("裁判回包缺少 dimensions 数组，无法判分："
                    + truncate(content));
        }
        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, String> reasons = new LinkedHashMap<>();
        List<String> orphanDimensions = new ArrayList<>();
        List<JudgeEvidenceRow> evidenceTable = new ArrayList<>();
        String evidence = evidenceText == null ? "" : evidenceText;
        for (JsonNode d : dims) {
            String name = d.path("name").asText(null);
            JsonNode scoreNode = d.path("score");
            String reason = d.path("reason").asText(null);
            if (name == null || name.isBlank() || !scoreNode.isNumber()
                    || reason == null || reason.isBlank()) {
                throw new ServiceException("裁判回包维度件缺 name/score/reason 必填字段，"
                        + "无法判分：维度=" + name + "，回包=" + truncate(content));
            }
            double score = scoreNode.asDouble();
            boolean knownDimension = dimensionNames.contains(name);
            boolean rangeOk = score >= 0 && score <= 100;
            boolean orphan;
            if (decomposed) {
                orphan = !rangeOk || !knownDimension
                        || !appendSubQuestionRows(d, name, evidence, evidenceTable);
            } else {
                orphan = !rangeOk || !knownDimension
                        || !anchorGrounded(d.path("anchor").asText(""), evidence);
            }
            if (orphan) {
                orphanDimensions.add(name);
                continue;
            }
            scores.put(name, score);
            reasons.put(name, reason);
        }
        return new JudgeVerdict(scores, reasons, orphanDimensions, evidenceTable);
    }

    /**
     * Appends one evidence row per atomic sub-question and reports whether all of
     * them carry a verbatim anchor found in the judged material.
     */
    private boolean appendSubQuestionRows(JsonNode dimension, String dimensionName,
                                          String evidence, List<JudgeEvidenceRow> evidenceTable) {
        JsonNode questions = dimension.path("subquestions");
        if (!questions.isArray() || questions.isEmpty()) {
            throw new ServiceException("decomposed rubric dimension carries no sub-questions: dimension="
                    + dimensionName + " (atomic sub-questions are required for this template)");
        }
        boolean allGrounded = true;
        for (JsonNode question : questions) {
            String text = question.path("question").asText(null);
            String answer = question.path("answer").asText(null);
            if (text == null || text.isBlank() || answer == null || answer.isBlank()) {
                throw new ServiceException("decomposed sub-question missing question/answer: dimension="
                        + dimensionName + " (both question and answer are required)");
            }
            String anchor = question.path("anchor").asText("");
            boolean grounded = anchorGrounded(anchor, evidence);
            evidenceTable.add(new JudgeEvidenceRow(dimensionName, text, answer, anchor, grounded));
            allGrounded = allGrounded && grounded;
        }
        return allGrounded;
    }

    private boolean anchorGrounded(String anchor, String evidence) {
        return anchor != null && !anchor.isBlank() && evidence.contains(anchor);
    }

    private String stripFence(String content) {
        if (content == null) {
            throw new ServiceException("裁判回包为空，无法判分");
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int first = text.indexOf('\n');
            int last = text.lastIndexOf("```");
            if (first > 0 && last > first) {
                return text.substring(first + 1, last).trim();
            }
        }
        return text;
    }

    private String truncate(String content) {
        if (content == null) {
            return "null";
        }
        return content.length() <= 200 ? content : content.substring(0, 200) + "...";
    }
}
