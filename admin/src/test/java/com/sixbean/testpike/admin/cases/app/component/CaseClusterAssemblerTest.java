package com.sixbean.testpike.admin.cases.app.component;

import com.sixbean.testpike.admin.cases.api.dto.CaseClusterView;
import com.sixbean.testpike.admin.cases.api.dto.CaseView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaseClusterAssemblerTest {

    private final CaseClusterAssembler assembler = new CaseClusterAssembler();

    @Test
    void groupsRowsSharingTheSameRuleAndDropsUniqueRows() {
        List<CaseView> rows = List.of(
                caseRow(11L, "TC-SYS-001", "主营品牌新增页在无数据权限时不拦截新增"),
                caseRow(12L, "TC-SYS-002", "登录页可正常打开"),
                caseRow(13L, "TC-SYS-003", "主营品牌新增页在无数据权限时不拦截新增"),
                caseRow(14L, "TC-SYS-004", "导出任务列表按创建时间倒序"));

        List<CaseClusterView> clusters = assembler.assemble(rows, 0.90, 50);

        assertEquals(1, clusters.size());
        CaseClusterView cluster = clusters.get(0);
        assertEquals(11L, cluster.representative().id(), "representative is the earliest member");
        assertEquals(2, cluster.size());
        assertEquals(List.of(11L, 13L), cluster.members().stream().map(m -> m.id()).toList());
    }

    @Test
    void keepsUnrelatedTitlesApartEvenWhenTheCutIsLoose() {
        List<CaseView> rows = List.of(
                caseRow(21L, "TC-A-021", "结算单打印入口可见"),
                caseRow(22L, "TC-A-022", "商品中心品牌列表分页可用"));

        assertTrue(assembler.assemble(rows, 0.90, 50).isEmpty());
    }

    @Test
    void rowsWithoutATitleNeverPair() {
        List<CaseView> rows = new ArrayList<>();
        rows.add(caseRow(31L, "TC-B-031", null));
        rows.add(caseRow(32L, "TC-B-032", "  "));

        assertTrue(assembler.assemble(rows, 0.90, 50).isEmpty());
    }

    @Test
    void ordersBySizeThenCaseNoAndHonoursTheClusterCap() {
        List<CaseView> rows = new ArrayList<>();
        rows.add(caseRow(41L, "TC-C-041", "巡检计划列表按状态筛选"));
        rows.add(caseRow(42L, "TC-C-042", "巡检计划列表按状态筛选"));
        rows.add(caseRow(43L, "TC-C-043", "巡检计划列表按状态筛选"));
        rows.add(caseRow(44L, "TC-D-044", "报告导出失败给出原因"));
        rows.add(caseRow(45L, "TC-D-045", "报告导出失败给出原因"));

        List<CaseClusterView> all = assembler.assemble(rows, 0.90, 50);
        assertEquals(2, all.size());
        assertEquals(3, all.get(0).size());
        assertEquals("TC-D-044", all.get(1).representative().caseNo());

        List<CaseClusterView> capped = assembler.assemble(rows, 0.90, 1);
        assertEquals(1, capped.size());
        assertEquals(3, capped.get(0).size());
    }

    @Test
    void emptyInputAndZeroCapYieldNothing() {
        assertTrue(assembler.assemble(List.of(), 0.90, 50).isEmpty());
        assertTrue(assembler.assemble(null, 0.90, 50).isEmpty());
        assertTrue(assembler.assemble(List.of(caseRow(51L, "TC-E-051", "同一句"), caseRow(52L, "TC-E-052", "同一句")), 0.90, 0).isEmpty());
    }

    private CaseView caseRow(long id, String caseNo, String title) {
        return new CaseView(id, caseNo, 201037L, title, null, null, 1, 2, "web", 1,
                null, 1, null, null, 1, null, 1L, null, null, List.of(), List.of(),
                0, null, null, false, 0, null, null, null, null);
    }
}
