package com.sixbean.testpike.common.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Template-variable contract for generated steps.
 * <p>
 * Diagnosis (live project 201037, 354 steps): 134 step descriptions referenced
 * template variables such as {@code {{ENV:ROLE_PAGE_ONLY}}} and
 * {@code {{DATA:BRAND_ID_OTHER}}} while the project's single environment row
 * carried an empty variable map and no data key existed at all. The executor
 * resolves placeholders against the project's environment rows and its data
 * pool, so those references were dead paths: the step could never run and the
 * tester had no way to tell why.
 * <p>
 * The contract parses every reference, validates the two resolvable families
 * against the real key sets and reports the rest with the three pieces a user
 * needs: which variable, where it is defined, and how to add it. Selector-like
 * prefixes ({@code {{LOCATOR:..}}}, {@code {{UI:..}}} and friends) are not a
 * dialect the platform understands, so they are reported as fabricated and the
 * guidance asks for a survey or an explicit anchor instead of another invented
 * name.
 */
public final class StepVariableContract {

    /** Prefixes the platform resolves; everything else is a fabricated dialect. */
    private static final Set<String> RESOLVABLE_PREFIXES = Set.of("ENV", "DATA", "VAR", "CRED");

    private static final Pattern REFERENCE =
            Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*([^}]*?)\\s*\\}\\}");

    private StepVariableContract() {
        // Static contract: no state, no injection.
    }

    /** One template reference carried by a step body. */
    public record Ref(Kind kind, String key, String token) {
    }

    /** One rejected reference with the guidance shown to the user. */
    public record Violation(Kind kind, String key, String guidance) {
    }

    /** Reference family. */
    public enum Kind {
        ENV,
        DATA,
        FABRICATED
    }

    /** Every distinct reference carried by the text, in order of appearance. */
    public static List<Ref> refsOf(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<Ref> refs = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = REFERENCE.matcher(text);
        while (matcher.find()) {
            String prefix = matcher.group(1);
            String key = matcher.group(2) == null ? "" : matcher.group(2).trim();
            String token = "{{" + prefix + ":" + key + "}}";
            if (!seen.add(prefix + '|' + key)) {
                continue;
            }
            if ("ENV".equals(prefix)) {
                refs.add(new Ref(Kind.ENV, key, token));
            } else if ("DATA".equals(prefix)) {
                refs.add(new Ref(Kind.DATA, key, token));
            } else if (!RESOLVABLE_PREFIXES.contains(prefix)) {
                refs.add(new Ref(Kind.FABRICATED, prefix, token));
            }
        }
        return refs;
    }

    /**
     * Validate one step body against the project's real key sets.
     *
     * @param envKeys  keys defined on the project's environment rows (exact match)
     * @param dataKeys keys defined in the project's data pool (exact match)
     * @return one violation per undefined or fabricated reference; empty = runnable
     */
    public static List<Violation> validate(String text, Set<String> envKeys, Set<String> dataKeys) {
        List<Violation> violations = new ArrayList<>();
        for (Ref ref : refsOf(text)) {
            switch (ref.kind()) {
                case ENV -> {
                    if (!contains(envKeys, ref.key())) {
                        violations.add(new Violation(Kind.ENV, ref.key(),
                                "步骤引用了未定义的环境变量 " + ref.token()
                                        + "：本项目环境配置里没有键 " + ref.key() + "。修法：项目设置 → 环境配置 → "
                                        + "选目标环境 → 变量表新增键 " + ref.key() + " 并保存，再重新生成该用例。"));
                    }
                }
                case DATA -> {
                    if (!contains(dataKeys, ref.key())) {
                        violations.add(new Violation(Kind.DATA, ref.key(),
                                "步骤引用了未定义的造数键 " + ref.token()
                                        + "：本项目造数集里没有键 " + ref.key() + "。修法：项目设置 → 造数工厂 → "
                                        + "选数据集 → 新增键 " + ref.key() + " 并保存，再重新生成该用例。"));
                    }
                }
                case FABRICATED -> violations.add(new Violation(Kind.FABRICATED, ref.key(),
                        "步骤引用了平台不解析的自造变量 " + ref.token()
                                + "：执行器只解析 {{ENV:键}}、{{DATA:键}}、{{VAR:键}} 与 {{CRED:键}}。"
                                + "修法：改用页面元素库已登记的元素锚，或在该步标注「需先测绘」后重新生成。"));
                default -> {
                    // Unreachable: every reference maps to one of the three kinds.
                }
            }
        }
        return violations;
    }

    /** One user-facing sentence naming the count and every rejected token. */
    public static String refusalMessage(List<Violation> violations) {
        if (violations == null || violations.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("步骤里有 ").append(violations.size())
                .append(" 处模板变量无法解析：");
        for (int i = 0; i < violations.size(); i++) {
            Violation violation = violations.get(i);
            if (i > 0) {
                sb.append("；");
            }
            sb.append(tokenOf(violation)).append("（").append(reasonOf(violation.kind())).append("）");
        }
        sb.append("。按各条给出的入口补齐后重新生成。");
        return sb.toString();
    }

    private static String tokenOf(Violation violation) {
        return switch (violation.kind()) {
            case ENV -> "{{ENV:" + violation.key() + "}}";
            case DATA -> "{{DATA:" + violation.key() + "}}";
            case FABRICATED -> "{{" + violation.key() + ":..}}";
        };
    }

    private static String reasonOf(Kind kind) {
        return switch (kind) {
            case ENV -> "环境变量未定义";
            case DATA -> "造数键未定义";
            case FABRICATED -> "自造变量平台不解析";
        };
    }

    private static boolean contains(Set<String> keys, String key) {
        return keys != null && keys.contains(key);
    }
}
