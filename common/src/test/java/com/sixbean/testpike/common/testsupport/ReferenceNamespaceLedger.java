package com.sixbean.testpike.common.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reads the tracked reference-namespace ledger from the repository root. */
public final class ReferenceNamespaceLedger {

    private static final String RELATIVE_PATH = "tools/reference_namespace_ledger.json";

    private ReferenceNamespaceLedger() {
    }

    public static JsonNode read() throws IOException {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve(RELATIVE_PATH))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException(
                    "ledger file not found above " + System.getProperty("user.dir"));
        }
        return new ObjectMapper().readTree(Files.readString(dir.resolve(RELATIVE_PATH)));
    }

    public static List<String> stringArray(JsonNode root, String field) {
        List<String> values = new ArrayList<>();
        root.path(field).forEach(node -> values.add(node.asText()));
        return values;
    }
}
