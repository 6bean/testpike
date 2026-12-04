package com.sixbean.testpike.common.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Output-granularity classifier for extracted requirement items.
 * <p>
 * Diagnosis (live project 201037, document sets DT and product centre): of 81
 * preview items 4 were pure control existence ("the page offers button X"), 5
 * came from the "purpose of this document" section, and 33 of 143 items in the
 * other set were document-structure lists or field-length statements. A human
 * reviewer discarded 136 of 143, so the recall layer was fine and the missing
 * piece was a shape judge: the preview had no signal telling an asset-layer
 * fragment (element, field definition, document meta) apart from a testable
 * business behaviour.
 * <p>
 * The judge answers one question per item: does the text read as a behaviour
 * that can be judged true or false, or is it material that belongs to the asset
 * layer (element library, field dictionary) or to document meta? It is
 * deliberately conservative in one direction only: anything carrying an action
 * verb plus a result marker stays {@link Verdict#BUSINESS_BEHAVIOUR}, because
 * 12 of the 18 control-mentioning sentences in the measured set were real
 * Classifying those as assets would delete work, which the batch forbids.
 * <p>
 * Consumers treat the verdict as a candidate hint only: no caller deletes or
 * rewrites an item because of it, and an undecided text stays business. See
 * {@link #classify(String, String)} for the precedence order.
 */
public final class RequirementItemShape {

    /** Shape of one extracted item, in precedence order of the judge. */
    public enum Verdict {
        /** Empty title and acceptance text: nothing to judge. */
        BLANK,
        /** Document meta paragraph (purpose, glossary, revision log, structure list). */
        META_INFO,
        /** Field length / dictionary / value-range definition: data item, asset layer. */
        DATA_ITEM,
        /** Control existence or label statement with neither action nor result. */
        ELEMENT_ANCHOR,
        /** Testable behaviour, rule or non-functional constraint. */
        BUSINESS_BEHAVIOUR
    }

    /** Meta sections that never yield requirement points. */
    private static final Pattern META_TITLE = Pattern.compile(
            "编写目的|文档目的|目的与范围|术语(表|定义)|名词解释|文档信息|文档说明|修订(记录|历史)" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|版本记录|变更记录|参考资料|相关文档|目录结构|文档结构|阅读指南|适用范围说明"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Field definition statements: length, dictionary, allowed values, type words. */
    private static final Pattern DATA_ITEM = Pattern.compile(
            "字段长度|长度(限制|不超过|最大|最小|为)|字符(长度|数限制)|必填(项|字段)?长度" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|(最大值|最小值|取值范围|枚举值|取值集合|字典值|可选值|下拉选项)" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|为\\s*(文本|字符串|字符|整数|长整数|数字|日期时间|日期|时间戳|金额|小数|布尔)\\s*\\d{0,6}"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Document-structure listings (table-of-contents prose) never yield requirement points. */ // no-cjk-keep: CJK requirement corpus keywords and fixtures
    private static final Pattern DOC_STRUCTURE = Pattern.compile(
            "(本册|本书|本文|本文件|本手册|本说明书)[^。；]{0,30}(收录|涵盖|列举|包含|说明|介绍)[^。；]{0,30}(章节|功能清单|目录|内容清单)"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Section (chapter) names under which extraction never yields requirement points. */
    private static final Pattern META_SECTION = Pattern.compile(
            "编写目的|引言|文档(信息|说明)|术语|名词解释|修订|版本记录|变更记录" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|适用范围|参考资料|目录结构|文档结构|阅读指南"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Existence verbs: a sentence built only from these plus a control name is an anchor. */
    private static final Pattern EXISTENCE = Pattern.compile(
            "提供|展示|显示|存在|包含|含有|可见|列出|罗列|具备"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Action verbs that make a sentence a behaviour even when a control is named. */
    private static final Pattern ACTION = Pattern.compile(
            "点击|单击|双击|输入|填写|选择|勾选|取消勾选|提交|保存|删除|新增|创建|编辑|修改|更新" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|查询|检索|搜索|筛选|排序|翻页|跳转|打开|关闭|上传|下载|导入|导出|复制|粘贴" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|切换|拖拽|滚动|刷新|生成|发送|接收|调用|触发|写入|读取|记录|统计|校验|拦截" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|置灰|禁用|启用|回滚|同步|复算|重试|取消|停止|启动|登录|登出|退出|授权"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Result markers: a judgement outcome the reader can verify. */
    private static final Pattern RESULT = Pattern.compile(
            "后(?!台)|则|并(?!发)|返回|跳转|提示|报错|成功|失败|置为|变为|状态(为|变成|保持)" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|增加到|减少到|不再|不能|禁止|拦截|校验|生成|写入|记录|出现|消失|置灰|排序为" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|等于|等于预期|匹配|包含(?!控件)|不包含|数量|条数|行数|次数|耗时"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    /** Control nouns: needed before an existence sentence may be called an anchor. */
    private static final Pattern CONTROL_NOUN = Pattern.compile(
            "按钮|输入框|文本框|搜索框|查询框|下拉框|下拉|列表|表格|图标|菜单|页签|标签页|开关|弹窗" // no-cjk-keep: CJK requirement corpus keywords and fixtures
                    + "|对话框|复选框|单选框|单选|多选|链接|卡片|字段|控件|工具栏|面包屑|分页器|提示框|浮层"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

     // no-cjk-keep: CJK requirement corpus keywords and fixtures
    private static final Pattern PAGE_NAME = Pattern.compile("[\\u4e00-\\u9fa5]{1,5}页"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

     // no-cjk-keep: CJK requirement corpus keywords and fixtures
    private static final Pattern QUOTED = Pattern.compile(
            "「[^」]*」|『[^』]*』|“[^”]*”|\\\"[^\\\"]*\\\"|《[^》]*》"); // no-cjk-keep: CJK requirement corpus keywords and fixtures

    private RequirementItemShape() {
        // Static contract: no state, no injection.
    }

    /** Text with control names, page names and quoted labels blanked: verbs inside those never count. */
    private static String stripNames(String text) {
        String withoutQuotes = QUOTED.matcher(text).replaceAll(" ");
        String withoutPages = PAGE_NAME.matcher(withoutQuotes).replaceAll(" ");
        return CONTROL_NOUN.matcher(withoutPages).replaceAll(" ");
    }

    /**
     * Classify one extracted item. Precedence: blank, meta section, field
     * definition, control existence (only when no action and no result),
     * business behaviour.
     *
     * @param title             item title as produced by the extraction chain
     * @param acceptanceCriteria acceptance text, may be null or blank
     * @return the verdict; never null
     */
    public static Verdict classify(String title, String acceptanceCriteria) {
        return classify(title, acceptanceCriteria, null);
    }

    /**
     * Classify one extracted item with its chapter name as an extra signal.
     * <p>
     * The measured document set carried 15 meta paragraphs whose text reads
     * like a plain statement ("the document serves as the shared baseline for
     * product, development and test"); only the chapter field ("purpose",
     * "glossary", "revision log") marks them. The chapter may only move text
     * that carries no action+result pair, so a real behaviour filed under an
     * ordinary chapter keeps its verdict, and a null chapter reproduces the
     * two-argument result byte for byte.
     *
     * @param title             item title as produced by the extraction chain
     * @param acceptanceCriteria acceptance text, may be null or blank
     * @param sectionName       chapter the item was extracted from, may be null
     * @return the verdict; never null
     */
    public static Verdict classify(String title, String acceptanceCriteria, String sectionName) {
        String head = title == null ? "" : title.trim();
        String body = acceptanceCriteria == null ? "" : acceptanceCriteria.trim();
        String all = head + " " + body;
        if (head.isEmpty() && body.isEmpty()) {
            return Verdict.BLANK;
        }
        if (META_TITLE.matcher(head).find()) {
            return Verdict.META_INFO;
        }
        boolean hasAction = ACTION.matcher(stripNames(all)).find();
        boolean hasResult = RESULT.matcher(stripNames(all)).find();
        if (!(hasAction && hasResult)) {
            String section = sectionName == null ? "" : sectionName.trim();
            if (!section.isEmpty() && META_SECTION.matcher(section).find()) {
                return Verdict.META_INFO;
            }
            if (DOC_STRUCTURE.matcher(all).find()) {
                return Verdict.META_INFO;
            }
        }
        if (DATA_ITEM.matcher(all).find()) {
            return Verdict.DATA_ITEM;
        }
        if (hasAction && hasResult) {
            return Verdict.BUSINESS_BEHAVIOUR;
        }
        if (!hasAction && CONTROL_NOUN.matcher(all).find() && EXISTENCE.matcher(all).find()) {
            return Verdict.ELEMENT_ANCHOR;
        }
        return Verdict.BUSINESS_BEHAVIOUR;
    }

    /** One-line operator hint for a verdict; business items carry none. */
    public static String hint(Verdict verdict) {
        return switch (verdict) {
            case META_INFO -> "document meta section: no requirement point expected";
            case DATA_ITEM -> "field definition: data item for the field dictionary, not a requirement point";
            case ELEMENT_ANCHOR -> "control statement without action or result: element anchor, not a requirement point";
            case BLANK -> "empty item";
            case BUSINESS_BEHAVIOUR -> "";
        };
    }

    /** Asset-layer verdicts that a reviewer should treat as candidates, not items. */
    public static boolean isAssetLayer(Verdict verdict) {
        return verdict == Verdict.META_INFO || verdict == Verdict.DATA_ITEM
                || verdict == Verdict.ELEMENT_ANCHOR;
    }

    /**
     * Group item texts by verdict for a preview or ledger summary. The
     * classification never removes an entry: the returned map only counts.
     *
     * @param titles       item titles, in preview order
     * @param acceptances  acceptance texts, same order; shorter lists are padded
     * @return per-verdict counts in enum order
     */
    public static List<String> describeAssetLayer(List<String> titles, List<String> acceptances) {
        List<String> notes = new ArrayList<>();
        if (titles == null) {
            return notes;
        }
        for (int i = 0; i < titles.size(); i++) {
            String acceptance = acceptances != null && i < acceptances.size() ? acceptances.get(i) : "";
            Verdict verdict = classify(titles.get(i), acceptance);
            if (isAssetLayer(verdict)) {
                notes.add(verdict.name() + ": " + hint(verdict));
            }
        }
        return notes;
    }
}
