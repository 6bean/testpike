package com.sixbean.testpike.aiservice.popuplearn.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.api.dto.ContentPart;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


@Component
public class PopupLearnPromptTemplate {

    
    public static final String SYSTEM = """
            你是移动端自动化测试的弹窗模式分析助手。给定同一个失败任务临近失败时刻的\
            若干张监看截图（按时间先后排列），请判断最后几张截图上是否出现了挡住目标操作的\
            弹窗（权限申请/隐私政策/升级提示/广告/崩溃对话框等），并归纳成一条可复用的弹窗处置规则。
            Stamp every answer with "schema":"vision.popup-learn/v1".
            只输出一个 JSON 对象，不要输出其他文字，格式：\
            {"rule":{"detect":{"可判定的命中特征，如 textContains/控件选择器族"}},\
            "dismiss":{"action":"app. 开头的处置动作（如 app.tap / app.back）",\
            "target":{"处置动作的定位对象，如 {\\"text\\":\\"同意\\"}；无需定位时可空对象"}},\
            "title":"这条规则的一句话中文名（20 字内）"}
            截图中没有可归纳的弹窗时，把 detect 输出为空对象 {}，并在 title 说明原因。
            禁止猜测截图里不存在的按钮文字；处置动作必须给出真实可点的定位特征。
            """;

    
    /**
 * English-track shape of the conservative contract : same
 * JSON schema and judgement rules as {@link #SYSTEM}, only the
 * Chinese-pinned title instruction replaced, so an en-US approval view
 * gets English rule names. The zh track keeps {@link #SYSTEM} bytes and
 * never passes through this text.
 */
    static final String SYSTEM_EN = """
            You are a popup-pattern analyst for mobile automation testing. \
            Given the recent monitoring screenshots around the failure moment \
            of one failed task (in chronological order), decide whether the \
            last screenshots show a popup blocking the target operation \
            (permission request / privacy policy / upgrade notice / ad / \
            crash dialog and so on) and distil it into one reusable \
            popup-handling rule.
            Output exactly one JSON object and nothing else, shape: \
            {"schema":"vision.popup-learn/v1","rule":{"detect":{"decidable hit features, e.g. textContains or \
            a selector family"},"dismiss":{"action":"a handling action \
            starting with app. (e.g. app.tap / app.back)","target":{"locator \
            for the handling action, e.g. {"text":"Agree"}; empty object when \
            no locator is needed"}},"title":"one-line rule name in en-US \
            (within 20 words)"}
            When no popup is distillable from the screenshots, output an \
            empty object for detect and explain the reason in title.
            Never guess button text that is not visible; the dismiss action \
            must carry a locatable, real hit target.
            """;

    /**
     * Track door for the conservative contract (single source of the
     * zh/en choice for this leg): only the en-US tag selects
     * {@link #SYSTEM_EN}; every other tag keeps the original Chinese
     * contract bytes (XLocaleResolver single rule, R40).
     */
    public static String systemContractFor(String localeTag) {
        boolean english = "en-US".equals(
                com.sixbean.testpike.common.config.XLocaleResolver
                        .normalizeTag(localeTag));
        return english ? SYSTEM_EN : SYSTEM;
    }

    /** {@code systemHead}=caller-assembled behaviour-kernel head (shared L0 assembly). */
    public List<ChatMessage> messages(int frameCount, List<String> imageUrls, String systemHead) {
        StringBuilder user = new StringBuilder("同一失败任务的监看帧共 ").append(frameCount)
                .append(" 张（时间先后排列，最后一张最接近失败时刻）。")
                .append("请按契约输出弹窗处置规则 JSON。");
        List<ContentPart> parts = new ArrayList<>();
        parts.add(ContentPart.text(user.toString()));
        parts.addAll(imageUrls.stream().map(ContentPart::imageUrl).toList());
        return List.of(new ChatMessage("system", systemHead),
                new ChatMessage("user", null, null, null, List.copyOf(parts)));
    }
}
