package com.sixbean.testpike.core.tool.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;


@Component
public class ToolSchemaValidator {

    
    private static final String META_SCHEMA_202012 =
            "https://json-schema.org/draft/2020-12/schema";

    private static final int MAX_KEYWORDS = 20;
    private static final int MAX_KEYWORD_LENGTH = 64;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JsonSchema metaSchema;

    public ToolSchemaValidator() {
        this.metaSchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(SchemaLocation.of(META_SCHEMA_202012));
    }

    
    public void validateSchema(String fieldLabel, String schemaText) {
        if (schemaText == null || schemaText.isBlank()) {
            return;
        }
        JsonNode node = parse(fieldLabel, schemaText);
        Set<ValidationMessage> errors = metaSchema.validate(node);
        if (!errors.isEmpty()) {
            String first = errors.iterator().next().getMessage();
            throw new ServiceException(fieldLabel + " violates the JSON Schema meta-schema: " + first
                    + " — adjust the tool's input/output schema on the Tools page and save again"
                    + " (shape: JSON Schema 2020-12, e.g. {\"type\":\"object\",\"properties\":{}})",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.schema.invalidSchema", fieldLabel, first);
        }
    }

    
    public JsonNode parse(String fieldLabel, String jsonText) {
        try {
            return objectMapper.readTree(jsonText);
        } catch (JsonProcessingException e) {
            throw new ServiceException(fieldLabel + " is not valid JSON: " + e.getOriginalMessage()
                    + " — check bracket, quote and comma pairing, then reopen the edit dialog and save again"
                    + " (shape: valid JSON such as {\"key\":\"value\"}; entry: Tools page -> edit tool)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.schema.invalidJson", fieldLabel, e.getOriginalMessage());
        }
    }

    
    /**
     * Normalizes the registered retrieval keyword list: array-only, trimmed,
     * de-duplicated, capped. Returns null for null/blank input so the column
     * default takes over, and the compact array text otherwise.
     */
    public String normalizeKeywordList(String fieldLabel, String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            return null;
        }
        JsonNode node = parse(fieldLabel, jsonText);
        if (!node.isArray()) {
            throw new ServiceException(fieldLabel + " must be a JSON array of words: enter the terms"
                    + " separated by commas on the Tools page (for example reconcile, receipt), then save again"
                    + " — the value received is " + abbreviate(jsonText),
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.keywords.notArray");
        }
        List<String> terms = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual()) {
                throw new ServiceException(fieldLabel + " may only contain words: remove the non-text"
                        + " element " + abbreviate(item.toString()) + " on the Tools page, then save again",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("tool.keywords.nonText");
            }
            String term = item.asText().trim();
            if (term.isEmpty()) {
                continue;
            }
            if (term.length() > MAX_KEYWORD_LENGTH) {
                throw new ServiceException(fieldLabel + " entry is too long (" + term.length()
                        + " characters, limit " + MAX_KEYWORD_LENGTH + "): please shorten \"" + abbreviate(term)
                        + "\" on the Tools page, then save again",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("tool.keywords.tooLong", MAX_KEYWORD_LENGTH);
            }
            if (!terms.contains(term)) {
                terms.add(term);
            }
        }
        if (terms.size() > MAX_KEYWORDS) {
            throw new ServiceException(fieldLabel + " holds " + terms.size() + " words, limit "
                    + MAX_KEYWORDS + ": please keep the most distinctive ones on the Tools page, then save again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.keywords.tooMany", MAX_KEYWORDS);
        }
        try {
            return objectMapper.writeValueAsString(terms);
        } catch (JsonProcessingException e) {
            throw new ServiceException(fieldLabel + " could not be stored (" + e.getOriginalMessage()
                    + "): reopen the edit dialog on the Tools page and save again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.keywords.unwritable");
        }
    }

    private String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').trim();
        return oneLine.length() <= 60 ? oneLine : oneLine.substring(0, 60) + "...";
    }

    public boolean sameJson(String a, String b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (a.equals(b)) {
            return true;
        }
        try {
            return objectMapper.readTree(a).equals(objectMapper.readTree(b));
        } catch (JsonProcessingException e) {
            return false;
        }
    }
}
