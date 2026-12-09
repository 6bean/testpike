package com.sixbean.testpike.core.common.component;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcelTemplateBuilderTest {

    @Test
    void templateWorkbookDeclaresNamedDefaultCellStyle() throws Exception {
        byte[] xlsx = ExcelTemplateBuilder.build(List.of("Account", "Name", "Role"), "Template");
        String stylesXml = readEntry(xlsx, "xl/styles.xml");
        assertNotNull(stylesXml, "styles part must exist in the template workbook");
        assertTrue(stylesXml.contains("<cellStyle name=\"Normal\""),
                "template must declare a named default cell style so strict readers do not warn");
        assertTrue(stylesXml.contains("cellStyles count=\"1\""));
    }

    @Test
    void patchedWorkbookKeepsAllOriginalParts() throws Exception {
        byte[] xlsx = ExcelTemplateBuilder.build(List.of("Account"), "Template");
        assertTrue(zipEntryNames(xlsx).contains("[Content_Types].xml"),
                "patching must preserve the package content-type map");
        assertTrue(zipEntryNames(xlsx).contains("xl/workbook.xml"));
    }

    private static String readEntry(byte[] xlsx, String target) throws Exception {
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (target.equals(entry.getName())) {
                    return new String(zin.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }

    private static List<String> zipEntryNames(byte[] xlsx) throws Exception {
        List<String> names = new java.util.ArrayList<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                names.add(entry.getName());
            }
        }
        return names;
    }
}
