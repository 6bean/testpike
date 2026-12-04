package com.sixbean.testpike.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Near-duplicate clustering single source: character-bigram Jaccard over
 * title and acceptance criteria, folded into clusters so the extraction
 * merge ring can judge "the same rule repeated" beyond exact title equality.
 */
class TitleIdempotentMergeSimilarityTest {

    private record Row(String title, String criteria) {
    }

    private static double similarity(String a, String b) {
        return TitleIdempotentMerge.similarity(a, b);
    }

    @Test
    @DisplayName("similarity folds full-width variants and ignores spacing")
    void similarityNormalizesBeforeComparing() {
        assertEquals(1.0, similarity("  登录失败提示  ", "登录失败提示"));  // no-cjk-keep: Chinese requirement corpus fixture
        assertEquals(1.0, similarity("Ｌｏｇｉｎ　ｐａｇｅ", "login page"));  // no-cjk-keep: full-width folding fixture
        assertEquals(0.0, similarity(null, "anything"));
        assertEquals(0.0, similarity("", "anything"));
        assertEquals(similarity("新增品牌", "保存品牌"), similarity("保存品牌", "新增品牌"));  // no-cjk-keep: Chinese requirement corpus fixture
    }

    @Test
    @DisplayName("same rule restated with a different title lands in one cluster")
    void sameRuleDifferentWordingClusters() {
        List<Row> rows = List.of(
                new Row("品牌名称必填校验",  // no-cjk-keep: Chinese requirement corpus fixture
                        "当品牌名称为空时点击保存，系统应拒绝保存并提示品牌名称不能为空"),  // no-cjk-keep: Chinese requirement corpus fixture
                new Row("保存品牌时名称不可为空",  // no-cjk-keep: Chinese requirement corpus fixture
                        "当品牌名称为空时点击保存，系统应拒绝保存并提示品牌名称不能为空"),  // no-cjk-keep: Chinese requirement corpus fixture
                new Row("品牌列表分页每页二十条", "打开品牌列表，默认每页显示二十条记录"));  // no-cjk-keep: Chinese requirement corpus fixture

        List<List<Row>> clusters = TitleIdempotentMerge.clusterNearDuplicates(
                rows, Row::title, Row::criteria, 0.75);

        assertEquals(2, clusters.size(), "the restated rule must join the first row");
        assertEquals(2, clusters.get(0).size());
        assertEquals(1, clusters.get(1).size());
    }

    @Test
    @DisplayName("exact title reuse clusters even when criteria differ in wording")
    void sameTitleClusters() {
        List<Row> rows = List.of(
                new Row("登录失败提示", "密码错误时提示用户名或密码错误"),  // no-cjk-keep: Chinese requirement corpus fixture
                new Row(" 登录失败提示 ", "账号被锁定时提示账号已锁定"));  // no-cjk-keep: Chinese requirement corpus fixture

        List<List<Row>> clusters = TitleIdempotentMerge.clusterNearDuplicates(
                rows, Row::title, Row::criteria, 0.85);

        assertEquals(1, clusters.size());
        assertEquals(2, clusters.get(0).size());
    }

    @Test
    @DisplayName("distinct rules stay apart at the shipped threshold")
    void distinctRulesStayApart() {
        List<Row> rows = List.of(
                new Row("新增品牌", "上传品牌图标不超过 2MB，超出时拒绝并提示文件过大"),  // no-cjk-keep: Chinese requirement corpus fixture
                new Row("删除品牌", "删除品牌前弹出确认，确认后列表不再显示该品牌"),  // no-cjk-keep: Chinese requirement corpus fixture
                new Row("品牌导出", "导出品牌清单为 CSV，包含名称与创建时间两列"));  // no-cjk-keep: Chinese requirement corpus fixture

        List<List<Row>> clusters = TitleIdempotentMerge.clusterNearDuplicates(
                rows, Row::title, Row::criteria, 0.85);

        assertEquals(3, clusters.size());
    }

    @Test
    @DisplayName("blank rows never collide and order is preserved")
    void blankRowsPassThroughInOrder() {
        List<Row> rows = List.of(
                new Row(null, null),
                new Row("", ""),
                new Row("有标题但无验收标准", null));  // no-cjk-keep: Chinese requirement corpus fixture

        List<List<Row>> clusters = TitleIdempotentMerge.clusterNearDuplicates(
                rows, Row::title, Row::criteria, 0.85);

        assertEquals(3, clusters.size());
        assertEquals(rows.get(0), clusters.get(0).get(0));
        assertEquals(rows.get(1), clusters.get(1).get(0));
        assertEquals(rows.get(2), clusters.get(2).get(0));
    }

    @Test
    @DisplayName("empty input answers an empty cluster list")
    void emptyInput() {
        assertTrue(TitleIdempotentMerge.clusterNearDuplicates(
                List.<Row>of(), Row::title, Row::criteria, 0.85).isEmpty());
        assertTrue(TitleIdempotentMerge.clusterNearDuplicates(
                null, Row::title, Row::criteria, 0.85).isEmpty());
    }
}
