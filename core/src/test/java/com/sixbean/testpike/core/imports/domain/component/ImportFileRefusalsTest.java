package com.sixbean.testpike.core.imports.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the import gate refusals: each refusal carries its
 * stable dictionary key with the file name as positional value, and the English
 * fallback keeps the file name and the repair entry.
 */
class ImportFileRefusalsTest {

    @Test
    void emptyFileCarriesFileName() {
        ServiceException refusal = ImportFileRefusals.emptyFile("cases.xlsx");
        assertKey(refusal, "import.file.empty", "cases.xlsx");
        assertTrue(refusal.getMessage().contains("Existing Data Import"),
                "fallback sentence must name the import entry: " + refusal.getMessage());
    }

    @Test
    void unreadableWorkbookCarriesFileName() {
        ServiceException refusal = ImportFileRefusals.unreadableWorkbook("fake.xlsx");
        assertKey(refusal, "import.file.unreadable", "fake.xlsx");
        assertTrue(refusal.getMessage().contains("not a readable .xlsx workbook"),
                "fallback sentence must name the unreadable format: " + refusal.getMessage());
    }

    @Test
    void noDataRowsCarriesFileName() {
        ServiceException refusal = ImportFileRefusals.noDataRows("empty.xlsx");
        assertKey(refusal, "import.file.no_data_rows", "empty.xlsx");
        assertTrue(refusal.getMessage().contains("below the header row"),
                "fallback sentence must name the missing data rows: " + refusal.getMessage());
    }
}
