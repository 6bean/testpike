package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the user import parser refusals: each refusal carries its stable
 * dictionary key and the offending values as positional parameters, and the
 * English fallback still names them plus a literal repair entry.
 */
class UserImportRefusalsTest {

    @Test
    void fileEmptyNamesFileName() {
        assertKey(UserImportRefusals.fileEmpty("users.xlsx"), "user.import.file_empty", "users.xlsx");
        ServiceException refusal = UserImportRefusals.fileEmpty("users.xlsx");
        assertTrue(refusal.getMessage().contains("users.xlsx"),
                "fallback sentence must name users.xlsx: " + refusal.getMessage());
    }

    @Test
    void formatInvalidNamesFileName() {
        assertKey(UserImportRefusals.formatInvalid("users.csv"), "user.import.format_invalid", "users.csv");
        ServiceException refusal = UserImportRefusals.formatInvalid("users.csv");
        assertTrue(refusal.getMessage().contains("users.csv"),
                "fallback sentence must name users.csv: " + refusal.getMessage());
    }

    @Test
    void noDataRowsNamesFileName() {
        assertKey(UserImportRefusals.noDataRows("empty.xlsx"), "user.import.no_data_rows", "empty.xlsx");
        ServiceException refusal = UserImportRefusals.noDataRows("empty.xlsx");
        assertTrue(refusal.getMessage().contains("empty.xlsx"),
                "fallback sentence must name empty.xlsx: " + refusal.getMessage());
    }
}
