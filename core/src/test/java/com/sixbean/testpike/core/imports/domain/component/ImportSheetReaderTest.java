package com.sixbean.testpike.core.imports.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Behaviour contract for the shared import sheet reader: the empty upload and
 * the unreadable workbook are refused with their dictionary keys, and the row
 * collector drops blank lines while numbering rows from the second sheet row.
 */
class ImportSheetReaderTest {

    @Test
    void emptyUploadIsRefusedWithFileName() {
        ServiceException refusal = org.junit.jupiter.api.Assertions.assertThrows(ServiceException.class,
                () -> ImportSheetReader.readRows(new byte[0], "cases.xlsx"));
        assertKey(refusal, "import.file.empty", "cases.xlsx");
    }

    @Test
    void plainBytesAreRefusedWithoutDataRows() {
        // EasyExcel treats bytes that are not a workbook as an empty sheet, so the
        // gate refuses them as "no data rows" while the unreadable key stays on the
        // delegate for bytes the reader library does reject.
        ServiceException refusal = org.junit.jupiter.api.Assertions.assertThrows(ServiceException.class,
                () -> ImportSheetReader.readRows(new byte[] {1, 2, 3}, "fake.xlsx"));
        assertKey(refusal, "import.file.no_data_rows", "fake.xlsx");
    }

    @Test
    void collectSkipsBlankRowsAndNumbersFromSecondSheetRow() {
        List<Map<Integer, String>> data = new ArrayList<>();
        data.add(Map.of(0, "first"));
        data.add(Map.of());
        data.add(null);
        data.add(Map.of(0, "second"));
        Map<Integer, String> seenAt = new HashMap<>();
        List<String> values = ImportSheetReader.collect(data, (rowNo, line) -> {
            seenAt.put(rowNo, line.get(0));
            return line.get(0);
        });
        assertEquals(List.of("first", "second"), values);
        assertEquals("first", seenAt.get(2));
        assertEquals("second", seenAt.get(5));
    }
}
