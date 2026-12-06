package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.user.api.dto.UserImportRow;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * User import accepts the template columns as plain .csv next to .xlsx
 * (column contract unchanged); junk and header-only csv payloads are
 * refused with the file named and the template entry pointed at.
 */
class UserCsvImportParserTest {

    private final UserExcelParser parser = new UserExcelParser();

    @Test
    void csvRowsMapToTheSameColumnContract() {
        String csv = "登录名,姓名,邮箱,手机,角色,初始密码\n"
                + "csvuser01,张三,a@example.com,13800000000,2,Passw0rd!\n";
        List<UserImportRow> rows = parser.parse(
                csv.getBytes(StandardCharsets.UTF_8), "名单.csv");
        assertEquals(1, rows.size());
        UserImportRow row = rows.get(0);
        assertEquals("csvuser01", row.username());
        assertEquals("张三", row.displayName());
        assertEquals(2, row.role());
        assertNull(row.failReason(), "valid row carries no failure: " + row.failReason());
        assertEquals(2, row.rowNumber(), "csv header row is skipped like the xlsx one");
    }

    @Test
    void bomPrefixedCsvStillParsesHeaderLine() {
        String csv = "\uFEFF登录名,姓名,邮箱,手机,角色,初始密码\n"
                + "csvuser02,李四,,,,,Passw0rd!\n";
        // 6 columns declared, extra empty cell tolerated the same way xlsx pads.
        List<UserImportRow> rows = parser.parse(
                csv.getBytes(StandardCharsets.UTF_8), "带BOM.csv");
        assertEquals("csvuser02", rows.get(0).username());
    }

    @Test
    void headerOnlyCsvRefusesWithNoDataRows() {
        String csv = "登录名,姓名,邮箱,手机,角色,初始密码\n";
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(csv.getBytes(StandardCharsets.UTF_8), "空表.csv"));
        assertTrue(ex.getMessage().contains("空表.csv"), "names the file: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("Row 1 is the header"), "explains the row layout: " + ex.getMessage());
    }

    @Test
    void singleJunkLineCsvIsRefusedNotImported() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse("not-a-csv".getBytes(StandardCharsets.UTF_8), "坏文件.csv"));
        assertTrue(ex.getMessage().contains("坏文件.csv"), "names the file: " + ex.getMessage());
    }
}
