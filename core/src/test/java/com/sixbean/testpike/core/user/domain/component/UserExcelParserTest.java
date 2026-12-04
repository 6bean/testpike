package com.sixbean.testpike.core.user.domain.component;

import com.alibaba.excel.EasyExcel;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Refusal-message coverage for the user import Excel parser (R63 three
 * elements: name the rejected input value, give the literal repair entry).
 */
class UserExcelParserTest {

    private final UserExcelParser parser = new UserExcelParser();

    @Test
    void emptyFileRefusalNamesFileAndTemplateEntry() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(new byte[0], "用户导入.xlsx"));
        assertTrue(ex.getMessage().contains("用户导入.xlsx"),
                "拒件须点名收到的文件名：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("Download template"),
                "repair must name the literal entry button: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("user management page"),
                "repair must name the page path: " + ex.getMessage());
    }

    @Test
    void badFormatRefusalNamesFileAndExpectedSuffix() {
        byte[] junk = "not-an-xlsx".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(junk, "名单.csv"));
        assertTrue(ex.getMessage().contains("名单.csv"),
                "拒件须点名收到的文件名：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("Download template"),
                "repair must name the literal entry button: " + ex.getMessage());
    }

    @Test
    void headerOnlyRefusalExplainsRowLayout() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<List<String>> head = List.of(
                List.of("登录名"), List.of("姓名"), List.of("邮箱"),
                List.of("手机"), List.of("角色"), List.of("初始密码"));
        EasyExcel.write(out).head(head).sheet("sheet1").doWrite(List.of());
        ServiceException ex = assertThrows(ServiceException.class,
                () -> parser.parse(out.toByteArray(), "空表.xlsx"));
        assertTrue(ex.getMessage().contains("空表.xlsx"),
                "拒件须点名收到的文件名：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("header"),
                "repair must explain the row layout: " + ex.getMessage());
    }
}
