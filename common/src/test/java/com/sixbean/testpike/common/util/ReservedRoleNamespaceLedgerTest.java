package com.sixbean.testpike.common.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.common.testsupport.ReferenceNamespaceLedger;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Keeps the Java save-gate reserved heads equal to the tracked ledger. */
class ReservedRoleNamespaceLedgerTest {

    @Test
    void reservedRoleNamesMatchLedger() throws IOException {
        JsonNode ledger = ReferenceNamespaceLedger.read();
        List<String> declared = ReferenceNamespaceLedger.stringArray(ledger, "reserved_role_names");
        Set<String> expected = new HashSet<>(declared);
        assertEquals(expected, ActionJsonValidator.RESERVED_ROLE_NAMES,
                "ActionJsonValidator.RESERVED_ROLE_NAMES drifted from "
                        + "tools/reference_namespace_ledger.json");
    }
}
