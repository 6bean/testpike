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

    /**
     * Authorised "needs human refinement" marker: a project with no registered
     * key still has to store a credential-free step, so the value slot carries
     * {@code {{REFINE:purpose}}} instead of a literal. Saving is legal; the
     * dispatch gate refuses to queue a task while any marker remains, and the
     * executor never resolves this prefix (the literal-write hazard the gate
     * prevents). One detection source for both doors.
     */
    public static final String REFINEMENT_PREFIX = "REFINE";

    private static final Pattern REFERENCE =
            Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*([^}]*?)\\s*\\}\\}");

    /**
     * Key shape the platform can actually register and resolve: the pool save
     * guard (tp_data_factory) and the executor resolvers both accept only this
     * identifier form, so a reference with any other key shape can never be
     * completed through the entries the undefined-key guidance shows.
     */
    private static final Pattern BUILDABLE_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

    /**
     * Generation-prompt clause stating the same key shape {@link #BUILDABLE_KEY}
     * enforces at the save gate: the model is told the identifier rule and the
     * write-the-value alternative before it emits an unresolvable CJK key,
     * instead of being refused afterwards. One source for prompt wording and
     * machine check (R40), so the two can never drift apart.
     */
    public static final String PROMPT_KEY_CLAUSE =
            "模板变量引用（{{ENV:键名}}、{{DATA:键名}}）的键名必须是以字母或下划线开头、" // no-cjk-keep: prompt clause sent to the LLM provider (business traffic, not UI copy)
                    + "仅含字母/数字/下划线且不超过 64 字符的标识符，禁中文、空格与符号键名；" // no-cjk-keep: prompt clause sent to the LLM provider (business traffic, not UI copy)
                    + "项目环境配置或数据池中没有现成键时，禁自造引用，直接在步骤中写具体值。"; // no-cjk-keep: prompt clause sent to the LLM provider (business traffic, not UI copy)

    private StepVariableContract() {
        // Static contract: no state, no injection.
    }

    /** One template reference carried by a step body. */
    public record Ref(Kind kind, String key, String token) {
    }

    /** One rejected reference with the guidance shown to the user. */
    public record Violation(Kind kind, String key, String token, String guidance) {
    }

    /** Reference family. */
    public enum Kind {
        ENV,
        DATA,
        /** Resolvable prefix whose key shape cannot be built or resolved anywhere. */
        MALFORMED_KEY,
        /** Authorised unresolved marker (save legal, dispatch blocked until refined). */
        REFINE,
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
            if ("ENV".equals(prefix) || "DATA".equals(prefix)) {
                if (BUILDABLE_KEY.matcher(key).matches()) {
                    refs.add(new Ref("ENV".equals(prefix) ? Kind.ENV : Kind.DATA, key, token));
                } else {
                    refs.add(new Ref(Kind.MALFORMED_KEY, key, token));
                }
            } else if (REFINEMENT_PREFIX.equals(prefix)) {
                refs.add(new Ref(Kind.REFINE, key, token));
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
                        violations.add(new Violation(Kind.ENV, ref.key(), ref.token(),
                                "步骤引用了未定义的环境变量 " + ref.token() // no-cjk-keep: operator-facing refusal wording, pre-existing contract text shape
                                        + "：本项目环境配置里没有键 " + ref.key() + "。修法：项目设置 → 环境配置 → " // no-cjk-keep: operator-facing refusal wording
                                        + "选目标环境 → 变量表新增键 " + ref.key() + " 并保存，再重新生成该用例。")); // no-cjk-keep: operator-facing refusal wording
                    }
                }
                case DATA -> {
                    if (!contains(dataKeys, ref.key())) {
                        violations.add(new Violation(Kind.DATA, ref.key(), ref.token(),
                                "步骤引用了未定义的造数键 " + ref.token() // no-cjk-keep: operator-facing refusal wording, pre-existing contract text shape
                                        + "：本项目造数集里没有键 " + ref.key() + "。修法：项目设置 → 造数工厂 → " // no-cjk-keep: operator-facing refusal wording
                                        + "选数据集 → 新增键 " + ref.key() + " 并保存，再重新生成该用例。")); // no-cjk-keep: operator-facing refusal wording
                    }
                }
                case MALFORMED_KEY -> violations.add(new Violation(Kind.MALFORMED_KEY, ref.key(), ref.token(),
                        "步骤引用了平台无法创建的键 " + ref.token() // no-cjk-keep: operator-facing refusal naming the rejected token
                                + "：键名必须为字母或下划线开头、仅含字母/数字/下划线（最长 64 字），" // no-cjk-keep: key shape the pool guard and executor accept
                                + "环境表与造数池都会拒绝其他形态的键名。修法：把该步引用改为合法键名" // no-cjk-keep: executable repair verb
                                + "（或本项目已存在的键），或直接在步骤里写值，再重新生成该用例。")); // no-cjk-keep: executable repair verb
                case REFINE -> {
                    // Authorised unresolved shape: legal to save, blocked at the
                    // dispatch door by refinementCount (same detection source).
                }
                case FABRICATED -> violations.add(new Violation(Kind.FABRICATED, ref.key(), ref.token(),
                        "步骤引用了平台不解析的自造变量 " + ref.token() // no-cjk-keep: operator-facing refusal wording, pre-existing contract text shape
                                + "：执行器只解析 {{ENV:键}}、{{DATA:键}}、{{VAR:键}} 与 {{CRED:键}}。" // no-cjk-keep: operator-facing refusal wording
                                + "修法：改用页面元素库已登记的元素锚，或在该步标注「需先测绘」后重新生成。")); // no-cjk-keep: operator-facing refusal wording
                default -> {
                    // Unreachable: every reference maps to one of the four kinds.
                }
            }
        }
        return violations;
    }

    /** True when the text still carries at least one authorised refinement marker. */
    public static boolean hasRefinement(String text) {
        return refinementCount(text) > 0;
    }

    /**
     * Single-source check for the save-gate placeholder whitelist: true when the
     * bare token body (the text between the braces, braces excluded) parses as
     * exactly one authorised refinement marker — prefix {@code REFINE} with a
     * non-blank purpose. Shapes that merely resemble the marker ({@code REFINE}
     * without a colon, {@code REFINE:} with no purpose, {@code REFINED:x},
     * lowercase {@code refine:x}) stay false, so delegating never widens the
     * grammar with a second allow list (R40). The dispatch door keeps blocking
     * via {@link #refinementCount}, the same parse source.
     */
    public static boolean isRefinementToken(String placeholderBody) {
        if (placeholderBody == null) {
            return false;
        }
        List<Ref> refs = refsOf("{{" + placeholderBody + "}}");
        return refs.size() == 1 && refs.get(0).kind() == Kind.REFINE
                && !refs.get(0).key().isBlank();
    }

    /** Distinct refinement markers carried by the text (the dispatch refusal count). */
    public static int refinementCount(String text) {
        int markers = 0;
        for (Ref ref : refsOf(text)) {
            if (ref.kind() == Kind.REFINE) {
                markers++;
            }
        }
        return markers;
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
            case MALFORMED_KEY -> violation.token();
            case REFINE -> violation.token();
            case FABRICATED -> "{{" + violation.key() + ":..}}";
        };
    }

    private static String reasonOf(Kind kind) {
        return switch (kind) {
            case ENV -> "环境变量未定义"; // no-cjk-keep: operator-facing refusal reason
            case DATA -> "造数键未定义"; // no-cjk-keep: operator-facing refusal reason
            case MALFORMED_KEY -> "键名不合法平台无法解析"; // no-cjk-keep: operator-facing refusal reason
            case REFINE -> "需人工精化后派发"; // no-cjk-keep: operator-facing refusal reason
            case FABRICATED -> "自造变量平台不解析"; // no-cjk-keep: operator-facing refusal reason
        };
    }

    private static boolean contains(Set<String> keys, String key) {
        return keys != null && keys.contains(key);
    }
}
