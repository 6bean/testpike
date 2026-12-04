package com.sixbean.testpike.core.tool.domain.component;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.domain.component.ZipPackSupport;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * name/type/category/description/body/tags/inputSchema/outputSchema/execKind/execSpec/
 *
 */
@Component
public class ToolPackSupport {

    
    public static final String CONTRACT_ENTRY = "tool.json";
    
    public static final String BODY_ENTRY = "body.md";
    
    static final int CONTRACT_MAX_BYTES = 1024 * 1024;

    private final ObjectMapper objectMapper = new ObjectMapper();

    
    public byte[] buildPack(Map<String, Object> contractFields, String docBody) {
        String json = writeJson(contractFields);
        if (docBody != null && !docBody.isEmpty()) {
            return ZipPackSupport.buildZip(Map.of(
                    CONTRACT_ENTRY, json, BODY_ENTRY, docBody));
        }
        return ZipPackSupport.buildZip(CONTRACT_ENTRY, json);
    }

    
    public ToolCreateInput parseToCreateInput(Long projectId, String filename, byte[] content) {
        String name = filename == null ? "" : filename.toLowerCase();
        String contractJson = name.endsWith(".zip")
                ? extractContract(ZipPackSupport.readEntries(content))
                : new String(content, StandardCharsets.UTF_8);
        Map<String, Object> contract = readContract(contractJson);
        Object nameValue = contract.get("name");
        if (nameValue == null || nameValue.toString().isBlank()) {
            throw new ServiceException("The tool contract is missing the required field \"name\" (tool name):"
                    + " add a name field to " + CONTRACT_ENTRY + " and retry the upload in the Import tool dialog"
                    + " on the Tool market page (example: {\"name\":\"order_query\"})",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.missingName", CONTRACT_ENTRY);
        }
        return new ToolCreateInput(projectId,
                nameValue.toString().trim(),
                asInt(contract.get("type")),
                asText(contract.get("category")),
                asText(contract.get("description")),
                asText(contract.get("body")),
                asJsonText(contract.get("tags")),
                asJsonText(contract.get("inputSchema")),
                asJsonText(contract.get("outputSchema")),
                asInt(contract.get("execKind")),
                asJsonText(contract.get("execSpec")),
                asInt(contract.get("timeoutMs")),
                Boolean.TRUE);
    }

    // ------------------------------------------------------------------
    // ------------------------------------------------------------------

    private String extractContract(Map<String, byte[]> entries) {
        byte[] json = entries.get(CONTRACT_ENTRY);
        if (json == null) {
            throw new ServiceException("No " + CONTRACT_ENTRY + " contract file was found inside the zip package:"
                    + " put " + CONTRACT_ENTRY + " at the package root and retry the upload in the Import tool"
                    + " dialog on the Tool market page (example: a zip holding " + CONTRACT_ENTRY + " and body.md)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.zipMissingContract", CONTRACT_ENTRY);
        }
        return new String(json, StandardCharsets.UTF_8);
    }

    private Map<String, Object> readContract(String json) {
        if (json == null || json.isBlank()) {
            throw new ServiceException("The tool contract (" + CONTRACT_ENTRY + ") is empty: fill in the contract"
                    + " content and retry the upload in the Import tool dialog on the Tool market page",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.contractEmpty", CONTRACT_ENTRY);
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > CONTRACT_MAX_BYTES) {
            throw new ServiceException("The tool contract (" + CONTRACT_ENTRY + ") exceeds the "
                    + CONTRACT_MAX_BYTES / (1024 * 1024) + " MB size limit: trim the description and schemas,"
                    + " then retry the upload in the Import tool dialog on the Tool market page",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.contractTooLarge", CONTRACT_ENTRY, CONTRACT_MAX_BYTES / (1024 * 1024));
        }
        try {
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<>() {
            });
            if (map == null) {
                throw new ServiceException("The tool contract (" + CONTRACT_ENTRY + ") must be a JSON object:"
                        + " rewrite it as an object and retry the upload in the Import tool dialog on the Tool market"
                        + " page (example: {\"name\":\"order_query\"})",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("tool.pack.contractNotObject", CONTRACT_ENTRY);
            }
            return map;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("The tool contract (" + CONTRACT_ENTRY + ") is not valid JSON: "
                    + e.getMessage() + " - fix the syntax and retry the upload in the Import tool dialog on the"
                    + " Tool market page (example: {\"name\":\"order_query\"})",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.contractInvalidJson", CONTRACT_ENTRY, e.getMessage());
        }
    }

    private static Integer asInt(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new ServiceException("The tool contract field \"" + value + "\" is not a valid integer:"
                    + " write numeric fields (type, execKind, timeoutMs) as plain numbers and retry the import"
                    + " in the Import tool dialog on the Tool market page (example: timeoutMs=60000)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.fieldNotInteger", value);
        }
    }

    private static String asText(Object value) {
        return value == null ? null : value.toString();
    }

    
    private String asJsonText(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof List<?> || value instanceof Map<?, ?>) {
            return writeJson(value);
        }
        return value.toString();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ServiceException("Failed to serialize the tool contract: " + e.getMessage()
                    + " - check the contract content for unsupported values and retry the upload in the"
                    + " Import tool dialog on the Tool market page",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.pack.serializeFailed", e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // ------------------------------------------------------------------

    
    public Map<String, Object> contractFields(Object name, Object type, Object category,
                                              Object description, Object body, Object tagsJson,
                                              Object inputSchemaJson, Object outputSchemaJson,
                                              Object execKind, Object execSpecJson,
                                              Object timeoutMs) {
        Map<String, Object> contract = new LinkedHashMap<>();
        putText(contract, "name", name);
        putInt(contract, "type", type);
        putText(contract, "category", category);
        putText(contract, "description", description);
        putText(contract, "body", body);
        putJson(contract, "tags", tagsJson);
        putJson(contract, "inputSchema", inputSchemaJson);
        putJson(contract, "outputSchema", outputSchemaJson);
        putInt(contract, "execKind", execKind);
        putJson(contract, "execSpec", execSpecJson);
        putInt(contract, "timeoutMs", timeoutMs);
        return contract;
    }

    
    public byte[] buildBundleJson(Map<String, Object> contractFields) {
        return writeJson(contractFields).getBytes(StandardCharsets.UTF_8);
    }

    private static void putText(Map<String, Object> contract, String key, Object value) {
        if (value != null) {
            contract.put(key, value.toString());
        }
    }

    private static void putInt(Map<String, Object> contract, String key, Object value) {
        if (value instanceof Number number) {
            contract.put(key, number.intValue());
        }
    }

    
    private void putJson(Map<String, Object> contract, String key, Object jsonText) {
        if (jsonText == null) {
            return;
        }
        try {
            contract.put(key, objectMapper.readTree(jsonText.toString()));
        } catch (Exception e) {
            contract.put(key, jsonText.toString());
        }
    }
}
