package com.sixbean.testpike.core.tool.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.domain.component.ZipPackSupport;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Contract-package parsing refusals carry a stable message key so the UI can
 * render the sentence in the reader's language. The readable message stays the
 * fallback for CLI callers and logs.
 */
class ToolPackContractValidationTest {

    private final ToolPackSupport support = new ToolPackSupport();

    private ServiceException upload(String filename, String contract) {
        return assertThrows(ServiceException.class,
                () -> support.parseToCreateInput(1L, filename, contract.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void missingNameCarriesMessageKeyAndContractEntry() {
        ServiceException ex = upload("tool.json", "{\"type\":1}");

        assertEquals("tool.pack.missingName", ex.getMessageKey());
        assertEquals("tool.json", ex.getParams()[0]);
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
    }

    @Test
    void zipWithoutContractEntryCarriesMessageKey() {
        byte[] zip = ZipPackSupport.buildZip("readme.md", "hello");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> support.parseToCreateInput(1L, "pack.zip", zip));

        assertEquals("tool.pack.zipMissingContract", ex.getMessageKey());
        assertEquals("tool.json", ex.getParams()[0]);
    }

    @Test
    void blankContractCarriesMessageKey() {
        ServiceException ex = upload("tool.json", "   ");

        assertEquals("tool.pack.contractEmpty", ex.getMessageKey());
        assertEquals("tool.json", ex.getParams()[0]);
    }

    @Test
    void overSizedContractCarriesMessageKey() {
        String padded = "{\"name\":\"x\",\"description\":\"" + "a".repeat(1024 * 1024) + "\"}";
        ServiceException ex = upload("tool.json", padded);

        assertEquals("tool.pack.contractTooLarge", ex.getMessageKey());
        assertEquals("tool.json", ex.getParams()[0]);
        assertEquals(1, ex.getParams()[1]);
    }

    @Test
    void nullContractCarriesObjectShapeMessageKey() {
        ServiceException ex = upload("tool.json", "null");

        assertEquals("tool.pack.contractNotObject", ex.getMessageKey());
    }

    @Test
    void malformedJsonCarriesMessageKeyAndParserDetail() {
        ServiceException ex = upload("tool.json", "{\"name\":");

        assertEquals("tool.pack.contractInvalidJson", ex.getMessageKey());
        assertEquals("tool.json", ex.getParams()[0]);
        assertNotNull(ex.getParams()[1]);
    }

    @Test
    void nonIntegerNumericFieldCarriesMessageKey() {
        ServiceException ex = upload("tool.json", "{\"name\":\"x\",\"timeoutMs\":\"abc\"}");

        assertEquals("tool.pack.fieldNotInteger", ex.getMessageKey());
        assertEquals("abc", ex.getParams()[0]);
    }

    @Test
    void validContractStillParses() {
        ToolCreateInput input = support.parseToCreateInput(1L, "tool.json",
                "{\"name\":\"order query\",\"type\":2}".getBytes(StandardCharsets.UTF_8));

        assertInstanceOf(ToolCreateInput.class, input);
        assertEquals("order query", input.name());
    }
}
