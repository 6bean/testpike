package com.sixbean.testpike.core.tool.infrastructure.dataobject;

import com.sixbean.testpike.core.tool.api.dto.ToolFcAssemblyItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Assembly-row projection tests: the registry function name carried in
 * {@code exec_spec->>'function'} must reach the FC assembly item verbatim
 * (coverageSummary / assertionDensity camelCase literals — the same face
 * values the internal analysis door accepts), while the user-facing display
 * name never doubles as a routing key. The SQL alias side is exercised by the
 * later three-way reconciliation segment; this class pins the row-to-record
 * mapping and the fail-closed write-flag fallback.
 */
class ToolFcAssemblyRowTest {

    @Test
    void functionNamePassesThroughToAssemblyItem() {
        ToolFcAssemblyRow row = new ToolFcAssemblyRow();
        row.setToolId(91L);
        row.setName("分析·需求覆盖摘要");
        row.setType(2);
        row.setExecKind(5);
        row.setInputSchemaJson("{\"type\":\"object\"}");
        row.setTimeoutMs(30000);
        row.setFunctionName("coverageSummary");

        ToolFcAssemblyItem item = row.toItem();

        assertEquals(5, item.execKind());
        assertEquals("coverageSummary", item.functionName());
        assertFalse(item.write(), "analysis schema carries no x-write = read semantics");
    }

    @Test
    void registeredExamplesReachTheAssemblyItem() {
        ToolFcAssemblyRow row = new ToolFcAssemblyRow();
        row.setToolId(92L);
        row.setName("apiAccess.catalog");
        row.setType(2);
        row.setInputSchemaJson("{\"type\":\"object\"}");
        row.setTimeoutMs(15000);
        row.setKeywordsJson("[]");
        row.setCatalogRevision("53:1795978187884");
        row.setExamplesJson("[{\"keyword\":\"tags\",\"onlyReachable\":true}]");

        ToolFcAssemblyItem item = row.toItem();

        assertEquals("[{\"keyword\":\"tags\",\"onlyReachable\":true}]", item.examplesJson(),
                "the registry examples travel verbatim to the FC assembly item");
        assertEquals("53:1795978187884", item.catalogRevision(),
                "revision stamping keeps its own slot");
    }

    @Test
    void absentExamplesStayNullNotGuessed() {
        ToolFcAssemblyRow row = new ToolFcAssemblyRow();
        row.setToolId(93L);
        row.setName("plain.tool");
        row.setType(2);
        row.setInputSchemaJson("{\"type\":\"object\"}");

        assertNull(row.toItem().examplesJson(),
                "a tool that registered none carries null, never a fabricated example");
    }

    @Test
    void absentFunctionNameStaysNullNotGuessed() {
        ToolFcAssemblyRow row = new ToolFcAssemblyRow();
        row.setToolId(11L);
        row.setName("kb_http");
        row.setType(2);
        row.setExecKind(1);
        row.setInputSchemaJson("{\"type\":\"object\"}");
        row.setTimeoutMs(5000);

        assertNull(row.toItem().functionName(),
                "an HTTP row without exec_spec.function stays null — never guessed from the name");
    }
}
