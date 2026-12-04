package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bidirectional fixtures for {@link RequirementItemShape}.
 * <p>
 * The measured document set held 18 sentences that mention a control; 12 of
 * them carried an action plus a result and were genuine behaviours. Those 12
 * must stay business or the judge deletes real work, so they are asserted one
 * by one. The asset-layer side is asserted with the three shapes the batch
 * names: control existence, field definition and document meta.
 */
class RequirementItemShapeTest {

    /** The 12 control-mentioning behaviours that must survive the judge. */
    private static final List<String[]> BEHAVIOURS = List.of(
            new String[]{"查询按钮返回匹配记录", "点击「查询」按钮，列表返回匹配记录"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"手机号格式校验", "输入错误的手机号后点击提交，系统提示格式校验失败"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"记住我保持登录", "在登录页勾选「记住我」并提交，下次打开仍保持登录状态"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"删除前校验订单", "删除已上架商品前，系统校验是否存在未完成订单"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"页签切换刷新数据", "切换页签，表格数据随之刷新"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"超大文件上传拦截", "上传超过 10MB 的文件，系统拦截并提示大小限制"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"搜索仅显示匹配行", "在搜索框输入关键字并回车，列表仅显示匹配行"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"导出报表留日志", "导出报表后，文件下载完成并记录操作日志"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"未登录跳转登录页", "未登录访问详情页，系统跳转登录页并提示登录"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"并发编辑版本冲突", "并发编辑同一用例，后提交的一侧提示版本冲突"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"币种换算金额", "选择币种为美元，金额字段按汇率换算并保留两位小数"}, // no-cjk-keep: CJK requirement corpus keywords and fixtures
            new String[]{"停用账号不能登录", "点击「停用」按钮后，该账号不能再登录"}); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    @Test
    void controlSentencesWithActionAndResultStayBusiness() {
        for (String[] row : BEHAVIOURS) {
            assertThat(RequirementItemShape.classify(row[0], row[1]))
                    .as("sentence must stay a requirement point: %s", row[0])
                    .isEqualTo(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR);
        }
    }

    @Test
    void existenceStatementsWithoutActionBecomeElementAnchors() {
        List<String> anchors = List.of(
                "登录页提供用户名输入框", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "商品中心页展示「导出」按钮", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "详情页存在「批量删除」按钮", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "系统包含三个页签控件"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        for (String title : anchors) {
            assertThat(RequirementItemShape.classify(title, ""))
                    .as("existence-only sentence: %s", title)
                    .isEqualTo(RequirementItemShape.Verdict.ELEMENT_ANCHOR);
        }
    }

    @Test
    void actionAloneWithoutResultStillStaysBusiness() {
        // Undecided text must never fall into the asset bucket: the judge is
        // only allowed to move an item when it is provably an asset fragment.
        assertThat(RequirementItemShape.classify("用户点击「编辑」按钮", "")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR);
    }

    @Test
    void fieldDefinitionSentencesBecomeDataItems() {
        List<String> fields = List.of(
                "订单号字段长度限制为 32 字符", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "支付方式枚举值为支付宝、微信、银行卡", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "备注字段最大值为 200 字", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "所属分类为下拉选项字典"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        for (String title : fields) {
            assertThat(RequirementItemShape.classify(title, "该字段在表单中录入")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    .as("field definition: %s", title)
                    .isEqualTo(RequirementItemShape.Verdict.DATA_ITEM);
        }
    }

    @Test
    void metaSectionsBecomeMetaInfo() {
        List<String> meta = List.of(
                "编写目的", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "术语表", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "文档信息", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "修订记录", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "参考资料", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "文档结构"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        for (String title : meta) {
            assertThat(RequirementItemShape.classify(title, "本文档描述商品中心的设计与实现")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    .as("meta section: %s", title)
                    .isEqualTo(RequirementItemShape.Verdict.META_INFO);
        }
    }

    @Test
    void fieldDefinitionsWithTypeWordsBecomeDataItems() {
        // Second measured family: 18 rows state a type plus a size without the
        // usual length keyword, which the first pattern missed.
        List<String> fields = List.of(
                "校验经营品牌预留字段3为文本60", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "联系电话为文本20", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "排序序号为整数8", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "上架时间为日期"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        for (String title : fields) {
            assertThat(RequirementItemShape.classify(title, ""))
                    .as("type-word field definition: %s", title)
                    .isEqualTo(RequirementItemShape.Verdict.DATA_ITEM);
        }
    }

    @Test
    void documentStructureListingBecomesMeta() {
        // Second measured family: 18 rows list what this volume covers.
        List<String> structures = List.of(
                "本册功能清单收录经营品牌主数据结构章节", // no-cjk-keep: CJK requirement corpus keywords and fixtures
                "本文涵盖商品主数据与价格章节"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        for (String title : structures) {
            assertThat(RequirementItemShape.classify(title, ""))
                    .as("document structure listing: %s", title)
                    .isEqualTo(RequirementItemShape.Verdict.META_INFO);
        }
    }

    @Test
    void sectionNameCarriesMetaSignalWhenTextHasNone() {
        // DT set: the meta signal lives only in the chapter field, the text
        // itself reads like a plain statement.
        assertThat(RequirementItemShape.classify(
                "文档须作为产品、开发、测试三方共用的需求基线与用例设计依据", "", "编写目的")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.META_INFO);
        assertThat(RequirementItemShape.classify("术语说明", "", "术语定义")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.META_INFO);
        // A real behaviour inside an ordinary chapter keeps its verdict: the
        // section signal may only move text that carries no action+result.
        assertThat(RequirementItemShape.classify(
                "点击「保存」按钮，系统提示保存成功", "", "经营品牌管理")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR);
        // Missing or unrelated chapter: the two-argument verdict is unchanged.
        assertThat(RequirementItemShape.classify("文档须作为需求基线", "", null)) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.classify("文档须作为需求基线", "")); // no-cjk-keep: CJK requirement corpus keywords and fixtures
    }

    @Test
    void blankItemsJudgeBlank() {
        assertThat(RequirementItemShape.classify(null, null))
                .isEqualTo(RequirementItemShape.Verdict.BLANK);
        assertThat(RequirementItemShape.classify("  ", " "))
                .isEqualTo(RequirementItemShape.Verdict.BLANK);
    }

    @Test
    void assetLayerHintCarriesOperatorReading() {
        assertThat(RequirementItemShape.isAssetLayer(RequirementItemShape.Verdict.ELEMENT_ANCHOR)).isTrue();
        assertThat(RequirementItemShape.isAssetLayer(RequirementItemShape.Verdict.DATA_ITEM)).isTrue();
        assertThat(RequirementItemShape.isAssetLayer(RequirementItemShape.Verdict.META_INFO)).isTrue();
        assertThat(RequirementItemShape.isAssetLayer(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR)).isFalse();
        assertThat(RequirementItemShape.hint(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR)).isEmpty();
        assertThat(RequirementItemShape.hint(RequirementItemShape.Verdict.ELEMENT_ANCHOR))
                .contains("element anchor");
    }

    @Test
    void describeAssetLayerCountsWithoutDroppingBusinessItems() {
        List<String> titles = List.of("登录页提供用户名输入框", "查询按钮返回匹配记录", "编写目的"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        List<String> acceptances = List.of("", "点击「查询」按钮，列表返回匹配记录", "本文档说明设计"); // no-cjk-keep: CJK requirement corpus keywords and fixtures
        List<String> notes = RequirementItemShape.describeAssetLayer(titles, acceptances);
        assertThat(notes).hasSize(2);
        assertThat(notes.get(0)).startsWith("ELEMENT_ANCHOR");
        assertThat(notes.get(1)).startsWith("META_INFO");
    }

    @Test
    void negativeControlProvesTheJudgeIsNotConstant() {
        // Same head, one variant with an action+result and one without: if the
        // judge were constant the two would land in the same bucket.
        assertThat(RequirementItemShape.classify("搜索框提供关键字", "")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.ELEMENT_ANCHOR);
        assertThat(RequirementItemShape.classify("搜索框提供关键字", "输入关键字后列表返回匹配行")) // no-cjk-keep: CJK requirement corpus keywords and fixtures
                .isEqualTo(RequirementItemShape.Verdict.BUSINESS_BEHAVIOUR);
    }
}
