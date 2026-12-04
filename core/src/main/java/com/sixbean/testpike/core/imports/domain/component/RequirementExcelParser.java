package com.sixbean.testpike.core.imports.domain.component;

import com.sixbean.testpike.core.imports.api.dto.ImportRequirementRow;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Component
public class RequirementExcelParser {

    
    public static final List<String> HEADERS =
            List.of("需求标题", "章节", "验收标准", "来源");

    public List<ImportRequirementRow> parse(byte[] file, String fileName) {
        Map<String, Integer> seenTitles = new HashMap<>();
        List<Map<Integer, String>> data = ImportSheetReader.readRows(file, fileName);
        return ImportSheetReader.collect(data, (rowNo, line) -> validate(rowNo, line, seenTitles));
    }

    private ImportRequirementRow validate(int rowNo, Map<Integer, String> line, Map<String, Integer> seenTitles) {
        String title = cell(line, 0);
        String chapter = cell(line, 1);
        String acceptance = cell(line, 2);
        String sourceRaw = cell(line, 3);

        String failReason = null;
        if (title.isEmpty()) {
            failReason = "需求标题不能为空";
        } else if (title.length() > 300) {
            failReason = "需求标题超过 300 字";
        } else {
            Integer dupRow = seenTitles.putIfAbsent(title, rowNo);
            if (dupRow != null) {
                failReason = "需求标题「" + title + "」与第 " + dupRow + " 行重复";
            }
        }
        Integer source = 3;
        if (failReason == null && !sourceRaw.isEmpty()) {
            String v = sourceRaw.endsWith(".0") ? sourceRaw.substring(0, sourceRaw.length() - 2) : sourceRaw;
            if (!v.equals("1") && !v.equals("2") && !v.equals("3")) {
                failReason = "来源仅支持 1=Jira 2=文档提取 3=手工，实际: " + sourceRaw;
            } else {
                source = Integer.parseInt(v);
            }
        }
        return new ImportRequirementRow(rowNo, title.isEmpty() ? null : title, chapter, acceptance, source, failReason);
    }

    private String cell(Map<Integer, String> line, int index) {
        String v = line.get(index);
        return v == null ? "" : v.trim();
    }
}
