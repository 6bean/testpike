package com.sixbean.testpike.common.genkit;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.common.testsupport.ReferenceNamespaceLedger;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Keeps the Java mock function whitelist equal to the tracked ledger. */
class MockFunctionNamespaceLedgerTest {

    @Test
    void mockFunctionsMatchLedgerInOrder() throws IOException {
        JsonNode ledger = ReferenceNamespaceLedger.read();
        List<String> declared = ReferenceNamespaceLedger.stringArray(ledger, "mock_functions");
        assertEquals(declared, MockTemplateResolver.MOCK_FUNCTIONS,
                "MockTemplateResolver.MOCK_FUNCTIONS drifted from "
                        + "tools/reference_namespace_ledger.json");
    }
}
