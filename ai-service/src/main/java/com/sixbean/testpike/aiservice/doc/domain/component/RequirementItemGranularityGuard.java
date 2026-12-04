package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Deterministic sieve that keeps requirement points at the behaviour layer.
 *
 * <p>Diagnosis behind it: the extraction prompt already carries the
 * five-way split clause, and the model still returns control-existence
 * statements ("the login page offers input box captchaInput"), document
 * metadata paragraphs and field-length rules as requirement points. The
 * measured rerun of the sampled document left 90 items with 20 candidates
 * (7 element, 13 metadata) even though the clause was physically in the
 * system prompt — instruction wording alone is not enough, so the accept
 * point needs a mechanical judgement.
 *
 * <p>The judgement order is the one the audit gate
 * ({@code tools/requirement_granularity_gate.py}) uses, and both
 * implementations are pinned to the same golden corpus
 * metadata first, then behaviour (an interaction verb together with a
 * result marker always survives, control noun or not), then data-item
 * definitions, then bare element existence. Chapter names may only move
 * text that carries no action-plus-outcome pair, so a real behaviour filed
 * under an ordinary chapter keeps its verdict — a false kill costs more
 * than a missed candidate.
 */
public final class RequirementItemGranularityGuard {

    /** Requirement-point layers; only {@link #BEHAVIOR} survives the sieve. */
    public enum Layer {
        BEHAVIOR,
        ELEMENT,
        DATA_ITEM,
        META
    }

    /** Interaction verbs; with a result marker they prove behaviour. */
    private static final Pattern ACTION = Pattern.compile(
            "点击|输入(?!框|项|区|值|长度)|填写|选择(?!框|器)|勾选|提交|保存|删除|新增|新建|修改|编辑|跳转|打开|关闭|返回|上传"
                    + "|下载|执行|调用|切换|拖拽|滑动|查询|检索|筛选|导入|导出|扫码|粘贴"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Result markers: the sentence says what the system does as a result. */
    private static final Pattern OUTCOME = Pattern.compile(
            "系统应|应显示|则应|后|并|提示|跳转到|跳转至|拒绝|拦截|成功|失败|停留在|置为"
                    + "|标记为|生成|写入|返回结果"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Document self-description; such sentences are never requirement points. */
    private static final Pattern META = Pattern.compile(
            "编写目的|修订记录|版本历史|版本变更|术语表|文档结构|本册|本手册|本文档|文档须|附录"
                    + "|参考资料|章节收录|清单收录|引言|目录"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Table-of-contents prose ("this volume covers chapter X"). */
    private static final Pattern STRUCTURE = Pattern.compile(
            "(本册|本书|本文|本文件|本手册|本说明书)[^。；]{0,30}(收录|涵盖|列举|包含|说明|介绍)[^。；]{0,30}(章节|功能清单|目录|内容清单)"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Chapter names that never yield requirement points. */
    private static final Pattern META_SECTION = Pattern.compile(
            "编写目的|引言|文档(信息|说明)|术语|名词解释|修订|版本记录|变更记录|适用范围|参考资料|目录结构|文档结构|阅读指南"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Field length / type / value range / dictionary membership. */
    private static final Pattern DATA_ITEM = Pattern.compile(
            "字段长度|字段取值|字段类型|长度为\\s*\\d+|不超过\\s*\\d+\\s*个?字符|最大长度|取值范围"
                    + "|字典|枚举值?|数据项|为\\s*(文本|字符串|字符|整数|长整数|数字|日期时间|日期|时间戳|金额|小数|布尔)\\s*\\d{0,6}"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Control nouns that mark an interface element. */
    private static final Pattern CONTROL = Pattern.compile(
            "按钮|输入框|下拉框|下拉列表|复选框|单选框|开关|图标|链接|控件|文本框|菜单项|标签页"
                    + "|进度条|弹窗|对话框"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    /** Control identifiers carried verbatim from a prototype (captchaInput). */
    private static final Pattern CAMEL = Pattern.compile("\\b[a-z]{2,}[A-Z][A-Za-z0-9]*\\b");

    /** Existence predicates of an element sentence. */
    private static final Pattern EXISTS = Pattern.compile("提供|展示|显示|存在|可见|出现|包含"); // no-cjk-keep: zh judgement corpus (detector patterns, not user copy)

    private RequirementItemGranularityGuard() {
    }

    /** Layer of one requirement-point sentence. */
    public static Layer classify(String title, String acceptance, String chapter) {
        String text = ((title == null ? "" : title) + " " + (acceptance == null ? "" : acceptance)).trim();
        if (text.isEmpty()) {
            return Layer.BEHAVIOR;
        }
        if (META.matcher(text).find()) {
            return Layer.META;
        }
        boolean hasAction = ACTION.matcher(text).find();
        boolean carriesBehaviour = hasAction && OUTCOME.matcher(text).find();
        if (!carriesBehaviour) {
            if (chapter != null && !chapter.isBlank() && META_SECTION.matcher(chapter).find()) {
                return Layer.META;
            }
            if (STRUCTURE.matcher(text).find()) {
                return Layer.META;
            }
        }
        if (carriesBehaviour) {
            return Layer.BEHAVIOR;
        }
        if (DATA_ITEM.matcher(text).find()) {
            return Layer.DATA_ITEM;
        }
        if (EXISTS.matcher(text).find()
                && (CONTROL.matcher(text).find() || CAMEL.matcher(text).find())
                && !hasAction) {
            return Layer.ELEMENT;
        }
        return Layer.BEHAVIOR;
    }

    /**
     * Keep the behaviour layer, dropping element / data-item / metadata rows.
     *
     * @param items      parsed extraction rows (title / acceptanceCriteria / chapter)
     * @param dropCounts receives one increment per dropped row keyed by its layer;
     *                   callers publish the numbers so a silent drop is impossible
     * @return the surviving rows, order preserved
     */
    public static List<Map<String, Object>> keepBehaviourItems(List<Map<String, Object>> items,
            Map<String, Integer> dropCounts) {
        if (items == null || items.isEmpty()) {
            return items == null ? List.of() : items;
        }
        List<Map<String, Object>> kept = new ArrayList<>(items.size());
        for (Map<String, Object> item : items) {
            Layer layer = classify(text(item, "title"), text(item, "acceptanceCriteria"),
                    text(item, "chapter"));
            if (layer == Layer.BEHAVIOR) {
                kept.add(item);
                continue;
            }
            if (dropCounts != null) {
                dropCounts.merge(layer.name().toLowerCase(), 1, Integer::sum);
            }
        }
        return kept;
    }

    private static String text(Map<String, Object> item, String key) {
        Object value = item == null ? null : item.get(key);
        return value instanceof String s ? s : null;
    }

    /** Stable human-readable summary of a drop tally ("element=2, meta=10"). */
    public static String describeDrops(Map<String, Integer> dropCounts) {
        if (dropCounts == null || dropCounts.isEmpty()) {
            return "";
        }
        Map<String, Integer> ordered = new LinkedHashMap<>();
        for (String key : new String[] {"element", "data_item", "meta"}) {
            Integer value = dropCounts.get(key);
            if (value != null && value > 0) {
                ordered.put(key, value);
            }
        }
        StringBuilder sb = new StringBuilder();
        ordered.forEach((key, value) -> {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(key).append('=').append(value);
        });
        return sb.toString();
    }
}
