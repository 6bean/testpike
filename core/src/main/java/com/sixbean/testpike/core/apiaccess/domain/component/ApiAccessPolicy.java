package com.sixbean.testpike.core.apiaccess.domain.component;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessGovernanceView;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessVerdict;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiEndpointSpec;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Decides whether the pass-through door may serve one cataloged endpoint.
 *
 * <p>Order matters and is deliberate: the master switch first (one documented kill path), then
 * shape facts the catalog already knows (write class, unreadable body/header shape), then the
 * registered exclusions, then the governance overlay. Everything the catalog cannot judge for
 * itself fails closed — an endpoint without a project anchor stays unreachable until a governance
 * row says somebody verified it.
 */
@Component
public class ApiAccessPolicy {

    /** Master switch (K8 hot-updatable). Ships enabled: the door is a read door by default. */
    public static final String KEY_ENABLED = "ai.api-access.enabled";

    /**
     * Change-landing switch (K8 hot-updatable), shipped OFF.
     *
     * <p>Deliberate exception to "AI features ship enabled": a door that writes is a production
     * change surface, so it stays closed until an operator opens it on the configuration page. The
     * refusal always names this key and the page, so being refused is actionable rather than a wall.
     */
    public static final String KEY_WRITE_ENABLED = "ai.api-access.write.enabled";

    /** Whether change landings are opened at all (read path never consults this). */
    public boolean writeEnabled() {
        return configReader.getBoolean(KEY_WRITE_ENABLED, false);
    }

    /** Page where the switch lives, spelled the way the user has to find it. */
    private static final String SWITCH_PAGE = "系统配置页（/configs）";

    /**
     * Path prefixes deliberately outside the door. Reasons are registered instead of silent so a
     * reader of a rejection learns which surface is off-limits and why. The spellings are the ones
     * this service actually maps (a live catalog read, not an assumption): credential material,
     * machine tokens, configuration values, provider key rows, MCP handshake material, the object
     * transfer doors and the dialog's own surfaces.
     */
    private static final Map<String, String> EXCLUDED_PREFIXES = excludedPrefixes();

    /**
     * Exact-entry exceptions inside otherwise-closed families. What is listed here is a single
     * field-projected read whose response type has no credential component at all — absence is
     * structural, not a masking filter, so the family's data-leak rationale never applies to it.
     * The exception never bypasses the governance overlay: the entry still needs a verified,
     * reachable row to be served. Adding an entry requires an explicit adjudication.
     */
    private static final Set<String> FAMILY_PROJECTION_EXCEPTIONS = Set.of(
            "GET /internal/llm-configs/{id}/projection");

    private final SystemConfigReader configReader;

    public ApiAccessPolicy(SystemConfigReader configReader) {
        this.configReader = configReader;
    }

    /**
     * Whether a confirmed change can be composed from what the entry declares.
     *
     * <p>Two shapes are safe and two are not. An entry that takes no payload at all (a delete by
     * path id, an update whose only inputs are path and query anchors) is the most natural change
     * there is, so it composes — the first cut of this guard refused exactly that case. An entry
     * whose payload is declared as a type must declare at least one field, otherwise the only thing
     * the door could send is a body nobody whitelisted. And an entry the door cannot address at all
     * (a required header it has no way to set) never lands.
     */
    static boolean composable(ApiEndpointSpec spec) {
        if (spec.bodyType() == null) {
            return spec.dispatchable() || spec.unsupportedBodyOnly();
        }
        return !spec.bodyFields().isEmpty();
    }

    /** The plain-words half of a composition refusal, so the reader learns what to fix. */
    static String compositionProblem(ApiEndpointSpec spec) {
        if (spec.bodyType() != null) {
            return "声明的请求体 " + spec.bodyType() + " 没有可用字段白名单";
        }
        return "该条目要读请求头，直通无法提供：" + spec.unsupportedReason();
    }

    /** Whether the door is enabled at all (read per call, so the K8 switch takes effect hot). */
    public boolean enabled() {
        return configReader.getBoolean(KEY_ENABLED, true);
    }

    /**
     * Policy verdict for one cataloged endpoint.
     *
     * @param spec       catalog entry, null when the caller named something unknown
     * @param governance overlay rows by endpoint key (empty tolerated)
     */
    public ApiAccessVerdict decide(ApiEndpointSpec spec, Map<String, ApiAccessGovernanceView> governance) {
        return decide(spec, governance, false);
    }

    /**
     * Verdict for a landing attempt as well.
     *
     * <p>A change entry may only be served when the change switch is open, the entry was written
     * into the governance table as verified (opt-in per family: generation makes reads automatic,
     * it does not authorize writes), and the shape can actually be composed. Everything else keeps
     * the read verdict rules.
     */
    public ApiAccessVerdict decide(ApiEndpointSpec spec, Map<String, ApiAccessGovernanceView> governance,
                                   boolean changeLanding) {
        return decide(spec, governance, changeLanding, List.of());
    }

    /**
     * Verdict with the closed-family roster appended to an excluded-family refusal.
     *
     * <p>The extra sweep is the live catalog; when present, a hit on a registered
     * closed family answers with the whole family in one refusal (count + one line
     * per endpoint) so the dialog model stops probing the closed faces one by one.
     * Callers without the catalog in hand keep the legacy single-line refusal.
     */
    public ApiAccessVerdict decide(ApiEndpointSpec spec, Map<String, ApiAccessGovernanceView> governance,
                                   boolean changeLanding, Collection<ApiEndpointSpec> catalogSweep) {
        if (!enabled()) {
            return ApiAccessVerdict.deny("接口直通当前已关闭，可在" + SWITCH_PAGE
                    + "打开参数 " + KEY_ENABLED + "（即时生效）后重试");
        }
        if (spec == null) {
            return ApiAccessVerdict.deny("接口目录里没有这个条目，先查目录再调用（目录列出可读条目及其参数）");
        }
        if (spec.writeClass() && !changeLanding) {
            // Checked before the shape reason: for a change-class endpoint the caller's next move
            // is the draft path, not a reshaped body, so the actionable reason wins.
            return ApiAccessVerdict.deny("直读门只放行只读条目；" + spec.httpMethod() + " " + spec.pathPattern()
                    + " 属变更，变更走草案确认，不在此门");
        }
        if (changeLanding && !spec.writeClass()) {
            return ApiAccessVerdict.deny("变更落地门只执行变更条目；" + spec.key() + " 是只读条目，请用直读门");
        }
        if (changeLanding && !writeEnabled()) {
            return ApiAccessVerdict.deny("接口直通的变更落地当前已关闭，可在" + SWITCH_PAGE
                    + "打开参数 " + KEY_WRITE_ENABLED + "（即时生效）；关闭期间草案仍会生成，但确认后不会执行");
        }
        if (changeLanding && !composable(spec)) {
            return ApiAccessVerdict.deny("该条目无法安全组装载荷：" + spec.key()
                    + "（" + compositionProblem(spec) + "）");
        }
        if (!changeLanding && !spec.dispatchable()) {
            return ApiAccessVerdict.deny("该条目形状不适配直通：" + spec.unsupportedReason());
        }
        if (changeLanding) {
            ApiAccessGovernanceView verified = governance.get(spec.key());
            if (verified == null || !verified.scopeVerified()) {
                // Reader-facing: where to do the work instead, not which internal table is
                // missing a row. The endpoint key stays as the traceable anchor.
                return ApiAccessVerdict.deny("该变更接口暂未开放到对话，请在对应功能页面执行："
                        + spec.key());
            }
        }
        for (Map.Entry<String, String> excluded : EXCLUDED_PREFIXES.entrySet()) {
            if (covers(excluded.getKey(), spec.pathPattern())) {
                if (FAMILY_PROJECTION_EXCEPTIONS.contains(spec.key())) {
                    // Registered single-entry exception: fall through to the governance overlay,
                    // which still has to verify and keep this entry reachable.
                    break;
                }
                return ApiAccessVerdict.deny("该面不在直通可达集：" + excluded.getValue() // no-cjk-keep: zh refusal corpus pinned until locale-key migration
                        + familyClosureNote(excluded.getKey(), catalogSweep));
            }
        }
        ApiAccessGovernanceView row = governance.get(spec.key());
        if (row != null && !row.reachable()) {
            String registered = row.excludeReason() == null || row.excludeReason().isBlank()
                    ? "请在对应功能页面操作" : row.excludeReason();
            // Neutral prefix: a closed row may have been withdrawn or may have never been
            // misstate the second case to the reader.
            return ApiAccessVerdict.deny("该条目暂未开放到对话：" + registered);
        }
        if (!changeLanding && spec.projectAnchor() == null && spec.userAnchor() == null
                && (row == null || !row.scopeVerified())) {
            // Only genuinely new scopeless endpoints ever reach this wall now: the 11-06 batch
            // registered the whole catalog, so every known face answers with its own reason.
            return ApiAccessVerdict.deny("该查询的数据可见范围尚未与页面对齐，暂未开放到对话，"
                    + "请在对应功能页面查看：" + spec.key());
        }
        return ApiAccessVerdict.allow();
    }

    /**
     * Boundary-aware family match: the path must be the family itself or continue into a segment of
     * it. A plain {@code startsWith} would let the "storage" family swallow "storage-stats" and any
     * other neighbour that merely begins with the same letters.
     */
    static boolean covers(String familyPrefix, String pathPattern) {
        return pathPattern.equals(familyPrefix) || pathPattern.startsWith(familyPrefix + "/");
    }

    /** Rows of one excluded-family roster inside a refusal (caps prompt growth). */
    static final int FAMILY_NOTE_ROW_CAP = 12;

    /** Lines of the closed-family map injected into the dialog tool skeleton. */
    static final int CLOSED_LINE_CAP = 32;

    /** Registered closed families as the single derivation source (never copy). */
    public static Map<String, String> excludedFamilies() {
        return EXCLUDED_PREFIXES;
    }

    /**
     * Roster appended to an excluded-family refusal: endpoint count plus one
     * line per closed endpoint, derived live from the catalog sweep passed by
     * the caller (governance-single-source posture — no hand-written list).
     */
    static String familyClosureNote(String prefix, Collection<ApiEndpointSpec> sweep) {
        List<ApiEndpointSpec> members = familyMembers(prefix, sweep);
        if (members.isEmpty()) {
            return "";
        }
        StringBuilder note = new StringBuilder("；同前缀封闭族共 ") // no-cjk-keep: roster header, zh refusal corpus
                .append(members.size()).append(" 个端点："); // no-cjk-keep: roster header, zh refusal corpus
        int shown = Math.min(members.size(), FAMILY_NOTE_ROW_CAP);
        for (int i = 0; i < shown; i++) {
            note.append("\n- ").append(members.get(i).key());
        }
        if (members.size() > shown) {
            note.append("\n- 另有 ").append(members.size() - shown).append(" 个同族端点未列出"); // no-cjk-keep: residual counter
        }
        note.append("\n该域已定性封闭，改用可达面或到对应功能页面操作。"); // no-cjk-keep: closure guidance, zh refusal corpus until locale keys
        return note.toString();
    }

    /**
     * One summary line per closed family for the dialog tool-skeleton section
     * (page-anchor aware: the current page's family sorts first, matching keeps
     * registration order). Hard-capped — this rides every dialog turn, the
     * full endpoint roster never does (catalog-stays-out-of-prompt ruling).
     */
    public static List<String> closedFamilyLines(Collection<ApiEndpointSpec> sweep, String routeHint) {
        Set<String> segments = routeSegments(routeHint);
        List<String> matched = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        for (Map.Entry<String, String> family : EXCLUDED_PREFIXES.entrySet()) {
            String count = "（" + familyMembers(family.getKey(), sweep).size() + " 个端点）："; // no-cjk-keep: zh count template on map lines
            String line = "- " + family.getKey() + count + family.getValue();
            String token = familyToken(family.getKey());
            // Exact path-segment equality: the /llm-configs page anchors the
            // llm-configs family only — a substring match would also drag in the
            // unrelated system-configs family and bury the page line's priority.
            if (!token.isEmpty() && segments.contains(token)) {
                matched.add(line);
            } else {
                rest.add(line);
            }
        }
        matched.addAll(rest);
        return matched.size() > CLOSED_LINE_CAP
                ? List.copyOf(matched.subList(0, CLOSED_LINE_CAP)) : List.copyOf(matched);
    }

    /** Lowercased non-empty path segments of one route hint (null-safe). */
    private static Set<String> routeSegments(String routeHint) {
        Set<String> segments = new java.util.HashSet<>();
        if (routeHint != null) {
            for (String part : routeHint.toLowerCase(Locale.ROOT).split("[^a-z0-9_-]+")) {
                if (!part.isBlank()) {
                    segments.add(part);
                }
            }
        }
        return segments;
    }

    /** Page-comparable token of a family prefix (/internal//storage spellings). */
    private static String familyToken(String prefix) {
        String trimmed = prefix.startsWith("/internal/")
                ? prefix.substring("/internal/".length()) : prefix;
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private static List<ApiEndpointSpec> familyMembers(String prefix, Collection<ApiEndpointSpec> sweep) {
        List<ApiEndpointSpec> members = new ArrayList<>();
        for (ApiEndpointSpec spec : sweep) {
            if (covers(prefix, spec.pathPattern())) {
                members.add(spec);
            }
        }
        return members;
    }

    /** Registered exclusion families (insertion order kept so rejections read predictably). */
    private static Map<String, String> excludedPrefixes() {
        Map<String, String> prefixes = new LinkedHashMap<>();
        prefixes.put("/internal/credentials", "凭据库接口交付的是密文材料，不属于对话可代持的面");
        prefixes.put("/internal/api-tokens", "机器令牌面交付即凭证，代读等于把凭证交给对话上下文");
        prefixes.put("/internal/mcp-auth", "MCP 授权材料面（握手与密钥交换），不由对话代持");
        prefixes.put("/internal/configs", "系统配置值含引用型密钥（tool.auth-ref 族），值面不外交给对话");
        prefixes.put("/internal/llm-configs", "模型清单行含供应商密钥引用，不开放为可代调面");
        prefixes.put("/internal/storage", "对象存储走带签直传直下，签名即凭证，不由本门代持");
        prefixes.put("/storage/files", "对象存储走带签直传直下，签名即凭证，不由本门代持");
        prefixes.put("/internal/ai/chat", "对话自身接口，开放会造成对话套对话的递归");
        prefixes.put("/internal/ai-chat", "对话自身接口（草稿、图片、工具产物），开放会造成对话套对话的递归");
        // Order-preserving view: the Map.copyOf form silently reordered families
        // (HashMap buckets), breaking both the documented refusal predictability and
        // the closed-family map's page-anchor-first contract.
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(prefixes));
    }
}
