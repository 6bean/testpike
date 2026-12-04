package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ValidationException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Loads and validates the shipped intent-selection golden pack.
 *
 * <p>The pack is a measurement instrument, so a malformed row is refused at
 * load time instead of being read leniently. The dangerous shape is a
 * misspelled expectation field: read leniently it would turn "the expected
 * silent answer" into the sample's meaning, and a wrong tool would then score as
 * a pass. Every refusal names the offending sample and field, points at the
 * pack file, and states that the pack must be corrected before a run starts.
 *
 * <p>Validation rules:
 * <ul>
 *   <li>root is an object whose {@code samples} array is present and non-empty;</li>
 *   <li>every sample id is a positive integer, unique within the pack;</li>
 *   <li>every utterance is non-blank;</li>
 *   <li>{@code expectedTool} is textual (blank means silence is expected);</li>
 *   <li>{@code expectedArguments} is an object when present, and a silence
 *       sample may not carry non-empty arguments (a contradictory instruction);</li>
 *   <li>unknown fields are refused on the root and on each sample, so a
 *       misspelled field cannot silently change a sample's meaning.</li>
 * </ul>
 */
public final class ToolSelectionGoldenSetLoader {

    /** Classpath location of the shipped pack. */
    public static final String DEFAULT_RESOURCE = "eval/tool-selection-golden.json";

    private static final Set<String> ROOT_FIELDS = Set.of("pack", "samples");

    private static final Set<String> SAMPLE_FIELDS =
            Set.of("id", "utterance", "expectedTool", "expectedArguments");

    private final ObjectMapper mapper;

    private final String resource;

    public ToolSelectionGoldenSetLoader(ObjectMapper mapper) {
        this(mapper, DEFAULT_RESOURCE);
    }

    ToolSelectionGoldenSetLoader(ObjectMapper mapper, String resource) {
        this.mapper = mapper;
        this.resource = resource;
    }

    /** Reads the shipped pack from the classpath. */
    public List<ToolSelectionGoldenSample> load() {
        try (InputStream stream = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream(resource)) {
            if (stream == null) {
                throw refuse("the golden pack " + resource + " is not on the classpath");
            }
            return parse(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException broken) {
            throw refuse("the golden pack " + resource + " could not be read: " + broken.getMessage());
        }
    }

    /** Validates one pack document and returns its samples in file order. */
    public List<ToolSelectionGoldenSample> parse(String document) {
        JsonNode root;
        try {
            root = mapper.readTree(document);
        } catch (IOException broken) {
            throw refuse("the golden pack " + resource + " is not valid json: " + broken.getMessage());
        }
        if (root == null || !root.isObject()) {
            throw refuse("the golden pack " + resource + " must be a json object carrying a samples array");
        }
        requireKnownFields(root, ROOT_FIELDS, "the pack root");
        JsonNode rows = root.get("samples");
        if (rows == null || !rows.isArray()) {
            throw refuse("the golden pack " + resource + " carries no samples array");
        }
        if (rows.isEmpty()) {
            throw refuse("the golden pack " + resource + " carries zero samples, so a run would measure nothing");
        }
        List<ToolSelectionGoldenSample> samples = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (JsonNode row : rows) {
            samples.add(readSample(row, seen));
        }
        return List.copyOf(samples);
    }

    private ToolSelectionGoldenSample readSample(JsonNode row, Set<Long> seen) {
        if (row == null || !row.isObject()) {
            throw refuse("a golden sample inside " + resource + " is not a json object");
        }
        JsonNode idNode = row.get("id");
        if (idNode == null || !idNode.isIntegralNumber() || idNode.longValue() <= 0) {
            throw refuse("a golden sample inside " + resource + " has no positive integer id (got "
                    + idNode + ")");
        }
        long id = idNode.longValue();
        requireKnownFields(row, SAMPLE_FIELDS, "sample " + id);
        if (!seen.add(id)) {
            throw refuse("sample " + id + " appears more than once (duplicate sample id)");
        }
        JsonNode utterance = row.get("utterance");
        if (utterance == null || !utterance.isTextual() || utterance.textValue().isBlank()) {
            throw refuse("sample " + id + " carries a blank utterance (got " + utterance + ")");
        }
        String expectedTool = "";
        JsonNode toolNode = row.get("expectedTool");
        if (toolNode != null && !toolNode.isNull()) {
            if (!toolNode.isTextual()) {
                throw refuse("sample " + id + " has a non-textual expectedTool (got " + toolNode + ")");
            }
            expectedTool = toolNode.textValue();
        }
        JsonNode arguments = row.get("expectedArguments");
        if (arguments != null && !arguments.isNull() && !arguments.isObject()) {
            throw refuse("sample " + id + " has a non-object expectedArguments (got " + arguments
                    + "); write the expected argument fields as a json object");
        }
        boolean silence = expectedTool.isBlank();
        boolean hasArguments = arguments != null && arguments.isObject() && !arguments.isEmpty();
        if (silence && hasArguments) {
            throw refuse("sample " + id + " expects silence but carries expectedArguments "
                    + arguments + "; drop the arguments or name the tool that should be called");
        }
        return new ToolSelectionGoldenSample(id, utterance.textValue(), expectedTool,
                silence ? null : arguments);
    }

    private void requireKnownFields(JsonNode node, Set<String> known, String where) {
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!known.contains(name)) {
                throw refuse(where + " carries the unknown field '" + name + "' (expected one of "
                        + known + ")");
            }
        }
    }

    private ValidationException refuse(String cause) {
        return new ValidationException(cause
                + ". Correct that row in " + resource
                + " (the intent-selection golden pack), then reload the pack - a run cannot start"
                + " on a malformed pack, otherwise a bad row would be scored as silent.");
    }
}
